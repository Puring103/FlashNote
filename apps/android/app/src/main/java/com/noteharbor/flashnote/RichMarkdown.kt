package com.noteharbor.flashnote

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.*
import org.json.JSONArray
import org.json.JSONObject

internal class RichDraft(source: String = "") {
    val parts = markdownParts(source)
    val source get() = parts.map { it.source }.filter { it.isNotEmpty() }.joinToString("\n\n")
    val composing get() = parts.any { it.field.composition != null }
}

internal fun markdownParts(source: String): List<MarkdownPart> {
    val rows = JSONArray(Native.editor(JSONObject().put("source", source).toString()))
    return List(rows.length()) { MarkdownPart(rows.getJSONObject(it)) }
}

internal class MarkdownPart(initial: JSONObject) {
    val mediaId: String? = initial.optString("id").ifEmpty { null }
    val depth = initial.optInt("depth")
    val focus = FocusRequester()
    private var snapshot by mutableStateOf(initial)
    var field by mutableStateOf(TextFieldValue(initial.optString("text")))
        private set
    val source get() = snapshot.getString("source")
    val blocks get() = snapshot.getJSONObject("document").getJSONArray("blocks")
    val syntax get() = snapshot.getJSONArray("syntax")

    fun update(next: TextFieldValue) {
        if (next.text == field.text) {
            if (next.selection != field.selection) {
                snapshot = JSONObject(snapshot.toString()).put("marks", JSONObject.NULL)
            }
            field = next
        } else {
            apply("replace", next = next)
        }
    }

    fun apply(action: String, block: Int = 0, next: TextFieldValue? = null) {
        val request = JSONObject()
            .put("document", snapshot.getJSONObject("document"))
            .put("marks", snapshot.opt("marks") ?: JSONObject.NULL)
            .put("start", field.selection.start).put("end", field.selection.end)
            .put("action", action).put("block", block)
        if (next != null) {
            request.put("text", next.text)
                .put("nextStart", next.selection.start).put("nextEnd", next.selection.end)
                .put("composing", next.composition != null)
        }
        val result = JSONObject(Native.editor(request.toString()))
        check(!result.has("error")) { result.optString("error") }
        val text = result.getString("text")
        snapshot = result
        field = TextFieldValue(
            text,
            TextRange(result.getInt("start"), result.getInt("end")),
            next?.takeIf { it.text == text }?.composition,
        )
    }
}

private const val TASK = "task"
private const val MARKER = "marker"
private const val CODE = "code"

private val bodyStyle = TextStyle(
    color = TextInk,
    fontSize = 16.sp,
    lineHeight = 26.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

@Composable
internal fun RichMarkdownField(
    part: MarkdownPart,
    placeholder: Boolean,
    readOnly: Boolean,
    onFocused: () -> Unit,
    onError: (String?) -> Unit,
) {
    val blocks = part.blocks
    val transformation = remember(blocks) { MarkdownLayout(blocks, part.syntax) }
    val textLayout = remember(part) { mutableStateOf<TextLayoutResult?>(null) }
    BasicTextField(
        value = part.field,
        onValueChange = { runCatching { part.update(it) }.onFailure { onError(it.message) } },
        visualTransformation = transformation,
        textStyle = bodyStyle,
        cursorBrush = SolidColor(ActionInk),
        readOnly = readOnly,
        onTextLayout = { textLayout.value = it },
        modifier = Modifier.fillMaxWidth().focusRequester(part.focus)
            .onFocusChanged { if (it.isFocused) onFocused() },
        decorationBox = { inner ->
            val onTask: ((Int) -> Unit)? = if (readOnly) null else { block ->
                runCatching { part.apply("toggleTask", block = block) }.onFailure { onError(it.message) }
            }
            Box(
                Modifier.fillMaxWidth().heightIn(min = if (placeholder) 140.dp else 26.dp)
                    .markdownDecoration(textLayout, onTask),
            ) {
                if (placeholder && part.field.text.isEmpty()) {
                    Text("记录…", style = bodyStyle, color = Color(0xFF666666))
                }
                inner()
            }
        },
    )
}

@Composable
internal fun MarkdownPreview(part: MarkdownPart, onTask: ((Int) -> Unit)? = null) {
    if (part.field.text.isEmpty() && part.source.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    val blocks = part.blocks
    val text = remember(blocks, uriHandler) {
        MarkdownLayout(blocks, part.syntax)
            .render(onLink = { destination -> runCatching { uriHandler.openUri(destination) } }).text
    }
    val textLayout = remember(part) { mutableStateOf<TextLayoutResult?>(null) }
    val taskActions = if (onTask == null) emptyList() else text
        .getStringAnnotations(TASK, 0, text.length)
        .map { task ->
            val index = task.item.substringBefore(':').toInt()
            val content = blocks.getJSONObject(index).getJSONArray("content")
            val label = (0 until content.length()).joinToString("") { content.getJSONObject(it).getString("text") }
            val action = if (task.item.endsWith(":true")) "取消完成" else "标记完成"
            CustomAccessibilityAction("$action：$label") { onTask(index); true }
        }
    Text(
        text,
        modifier = Modifier.fillMaxWidth().markdownDecoration(textLayout, onTask)
            .semantics { if (taskActions.isNotEmpty()) customActions = taskActions },
        style = bodyStyle,
        onTextLayout = { textLayout.value = it },
    )
}

private fun TextLayoutResult.annotations(tag: String) =
    layoutInput.text.getStringAnnotations(tag, 0, layoutInput.text.length)

private fun TextLayoutResult.markerBounds(offset: Int, inset: Float, edge: Float): Rect {
    val line = getLineForOffset(offset)
    val origin = getHorizontalPosition(offset, usePrimaryDirection = true)
    val left = (origin - inset).coerceAtLeast(0f)
    val top = (getLineTop(line) + getLineBottom(line) - edge) / 2
    return Rect(left, top, left + edge, top + edge)
}

@Composable
private fun Modifier.markdownDecoration(
    textLayout: State<TextLayoutResult?>,
    onTask: ((Int) -> Unit)?,
): Modifier {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val latestOnTask by rememberUpdatedState(onTask)
    return drawWithContent {
        val layout = textLayout.value
        if (layout != null) {
            for (code in layout.annotations(CODE)) {
                val top = layout.getLineTop(layout.getLineForOffset(code.start))
                val bottom = layout.getLineBottom(layout.getLineForOffset(code.end - 1))
                drawRect(Color(0xFFEFEFEF), Offset(0f, top), Size(size.width, bottom - top))
            }
        }
        drawContent()
        if (layout != null) {
            for (marker in layout.annotations(MARKER)) {
                val label = textMeasurer.measure(marker.item, TextStyle(color = ActionInk, fontSize = 16.sp))
                val inset = if (marker.item == "│") 14.dp.toPx() else 24.dp.toPx()
                val bounds = layout.markerBounds(marker.start, inset, label.size.height.toFloat())
                drawText(label, topLeft = bounds.topLeft)
            }
            for (task in layout.annotations(TASK)) {
                val edge = 15.dp.toPx()
                val bounds = layout.markerBounds(task.start, 24.dp.toPx(), edge)
                val corners = CornerRadius(3.dp.toPx())
                if (task.item.endsWith(":true")) {
                    drawRoundRect(ActionInk, bounds.topLeft, bounds.size, corners)
                    val tick = Path().apply {
                        moveTo(bounds.left + edge * .20f, bounds.top + edge * .50f)
                        lineTo(bounds.left + edge * .40f, bounds.top + edge * .70f)
                        lineTo(bounds.left + edge * .80f, bounds.top + edge * .30f)
                    }
                    drawPath(tick, CardPaper, style = Stroke(1.6.dp.toPx()))
                } else {
                    drawRoundRect(Muted, bounds.topLeft, bounds.size, corners, style = Stroke(1.dp.toPx()))
                }
            }
        }
    }.pointerInput(textLayout, density, onTask != null) {
        if (latestOnTask == null) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            val layout = textLayout.value ?: return@awaitEachGesture
            val task = layout.annotations(TASK).firstOrNull {
                val bounds = layout.markerBounds(it.start, 24.dp.toPx(), 15.dp.toPx())
                Rect(bounds.left - 4.dp.toPx(), bounds.top - 4.dp.toPx(),
                    bounds.right + 4.dp.toPx(), bounds.bottom + 4.dp.toPx()).contains(down.position)
            } ?: return@awaitEachGesture
            down.consume()
            waitForUpOrCancellation(PointerEventPass.Initial)?.let { up ->
                up.consume()
                latestOnTask?.invoke(task.item.substringBefore(':').toInt())
            }
        }
    }
}

private class MarkdownLayout(private val blocks: JSONArray, private val syntax: JSONArray) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText = render(text)

    fun render(input: AnnotatedString? = null, onLink: ((String) -> Unit)? = null): TransformedText {
        val originalOffsets = mutableListOf<Int>()
        val displayOffsets = mutableListOf<Int>()
        var original = 0
        val rendered = buildAnnotatedString {
            fun prefix(value: String) {
                repeat(value.length) { displayOffsets.add(original) }
                append(value)
            }
            fun content(value: String) {
                for (character in value) {
                    originalOffsets.add(length)
                    displayOffsets.add(original++)
                    append(character)
                }
            }
            for (index in 0 until blocks.length()) {
                val block = blocks.getJSONObject(index)
                val kind = block.get("kind")
                val data = kind as? JSONObject
                val heading = data?.optInt("Heading") ?: 0
                val bullet = data?.optJSONObject("Bullet")
                val ordered = data?.optJSONObject("Ordered")
                val task = data?.optJSONObject("Task")
                val code = data?.has("Code") == true
                val list = bullet ?: ordered ?: task
                val marker = when {
                    ordered != null -> "${ordered.getLong("number")}."
                    bullet != null -> "•"
                    kind == "Quote" -> "│"
                    else -> ""
                }
                val start = length
                val lineHeight = when (heading) {
                    1 -> 34.sp
                    2 -> 31.sp
                    3 -> 29.sp
                    else -> if (code) 21.sp else 26.sp
                }
                val inset = when {
                    list != null -> 26 + list.optInt("depth") * 16
                    kind == "Quote" -> 14
                    code -> 12
                    else -> 0
                }
                if (task != null || marker.isNotEmpty() || code) prefix("\u200B")
                if (task != null) addStringAnnotation(TASK, "$index:${task.optBoolean("checked")}", start, start + 1)
                if (marker.isNotEmpty()) addStringAnnotation(MARKER, marker, start, start + 1)
                val textStart = length
                val spans = block.getJSONArray("content")
                for (spanIndex in 0 until spans.length()) {
                    val span = spans.getJSONObject(spanIndex)
                    val marks = span.getJSONObject("marks")
                    val link = !marks.isNull("link")
                    val mono = code || marks.optBoolean("code")
                    val style = SpanStyle(
                        fontSize = when (heading) {
                            1 -> 24.sp
                            2 -> 21.sp
                            3 -> 19.sp
                            else -> if (mono) 14.sp else 16.sp
                        },
                        fontWeight = if (heading > 0 || marks.optBoolean("bold")) FontWeight.Bold else null,
                        fontStyle = if (marks.optBoolean("italic")) FontStyle.Italic else null,
                        fontFamily = if (mono) FontFamily.Monospace else null,
                        background = if (marks.optBoolean("code") && !code) Color(0xFFEAEAEA) else Color.Unspecified,
                        color = if (link || marks.optBoolean("image")) ActionInk else TextInk,
                        textDecoration = TextDecoration.combine(buildList {
                            if (link) add(TextDecoration.Underline)
                            if (marks.optBoolean("strike")) add(TextDecoration.LineThrough)
                        }),
                    )
                    val value = span.getString("text")
                    val url = marks.optString("link")
                    withStyle(style) {
                        if (onLink != null && link && url.substringBefore(':').lowercase() in setOf("http", "https", "mailto")) {
                            withLink(LinkAnnotation.Url(url, linkInteractionListener = { onLink(url) })) { content(value) }
                        } else {
                            content(value)
                        }
                    }
                }
                val colors = syntax.getJSONArray(index)
                for (colorIndex in 0 until colors.length()) {
                    val range = colors.getJSONArray(colorIndex)
                    val color = Color(range.getLong(2) or 0xFF000000)
                    addStyle(SpanStyle(color = color), textStart + range.getInt(0), textStart + range.getInt(1))
                }
                if (code) addStringAnnotation(CODE, "", start, length)
                // A paragraph style boundary already starts a new Compose paragraph.
                // Preserve the source newline for the caret without drawing a second blank line.
                if (index < blocks.length() - 1) content("\u200B")
                if (start == length && index > 0) prefix("\u200B")
                if (start < length) {
                    addStyle(ParagraphStyle(
                        lineHeight = lineHeight,
                        textIndent = TextIndent(firstLine = inset.sp, restLine = inset.sp),
                    ), start, length)
                }
            }
        }
        // Compose can briefly request a new input value before recomposition delivers its layout.
        if (input != null && input.length != original) return TransformedText(input, OffsetMapping.Identity)
        originalOffsets.add(rendered.length)
        return TransformedText(rendered, object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = originalOffsets[offset]
            override fun transformedToOriginal(offset: Int) = displayOffsets.getOrElse(offset) { original }
        })
    }
}
