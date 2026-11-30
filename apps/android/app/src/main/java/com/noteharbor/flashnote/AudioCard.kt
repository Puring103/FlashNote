package com.noteharbor.flashnote

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
internal fun AudioCard(
    item: Attachment,
    file: File,
    player: NoteAudioPlayer,
    expanded: Boolean,
    onExpand: () -> Unit,
    transcribing: Boolean,
    onTranscribe: (() -> Unit)?,
    onSaveTranscript: ((String, () -> Unit) -> Unit)?,
) {
    val peaks by produceState(FloatArray(39), file) {
        value = withContext(Dispatchers.IO) { Native.waveform(file.path) }
    }
    var transcriptDraft by remember(item.id) { mutableStateOf<String?>(null) }
    val processing = transcribing || item.audioState == "Processing"
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Quiet,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, Edge),
    ) {
        Column {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 6.dp).heightIn(min = 44.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val playing = player.active == file
                FilledIconButton(
                    onClick = { player.toggle(file) },
                    enabled = !transcribing,
                    modifier = Modifier.size(44.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = ActionInk, contentColor = CardPaper),
                ) {
                    LineIcon(if (playing) "stop" else "play",
                        if (playing) "停止播放" else if (item.audioBlock != null) "播放录音" else "播放 ${item.name}",
                        color = LocalContentColor.current)
                }
                if (item.audioBlock == null) {
                    Text(item.name, Modifier.weight(1f), fontSize = 14.sp, color = TextInk)
                } else {
                    Canvas(Modifier.weight(1f).height(28.dp)) {
                        val stride = (size.width / peaks.size).coerceAtMost(4.dp.toPx())
                        val width = (stride * 0.5f).coerceAtMost(2.dp.toPx())
                        peaks.forEachIndexed { index, peak ->
                            val height = (3f + peak * 23f).dp.toPx()
                            drawRoundRect(ActionInk, Offset(index * stride, (size.height - height) / 2),
                                Size(width, height), CornerRadius(width / 2))
                        }
                    }
                    val seconds = item.durationMs / 1000
                    Text(String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60),
                        fontSize = 14.sp, color = TextInk)
                    if (processing) CircularProgressIndicator(Modifier.size(20.dp), color = ActionInk, strokeWidth = 2.dp)
                    else QuietAction(if (expanded) "down" else "right", if (expanded) "收起转写" else "展开转写", onClick = onExpand)
                }
            }
            if (processing) {
                Text("转写中…", Modifier.padding(start = 54.dp, bottom = 10.dp), fontSize = 12.sp, color = Muted)
            } else if (expanded && item.audioBlock != null) {
                HorizontalDivider(color = Edge)
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    val transcript = item.transcript
                    val draft = transcriptDraft
                    when {
                        draft != null -> {
                            val focus = remember { FocusRequester() }
                            val keyboard = LocalSoftwareKeyboardController.current
                            OutlinedTextField(draft, { transcriptDraft = it }, Modifier.fillMaxWidth().focusRequester(focus))
                            LaunchedEffect(focus) { focus.requestFocus(); keyboard?.show() }
                        }
                        transcript != null -> Text(transcript, color = TextInk, fontSize = 16.sp, lineHeight = 24.sp)
                        else -> Text(item.audioError ?: "尚未转写", color = if (item.audioError == null) Muted else MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                    if (transcript == null && onTranscribe != null) {
                        TextButton(onClick = onTranscribe) { Text("转写") }
                    } else if (transcript != null && onSaveTranscript != null) {
                        QuietAction(if (draft == null) "pencil" else "tick",
                            if (draft == null) "编辑转写" else "保存转写") {
                            if (draft == null) transcriptDraft = transcript
                            else onSaveTranscript(draft) { transcriptDraft = null }
                        }
                    }
                }
            }
        }
    }
}
