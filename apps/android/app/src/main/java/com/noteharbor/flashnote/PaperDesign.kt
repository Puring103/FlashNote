package com.noteharbor.flashnote

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*

// Match apps/desktop/src/ui.rs exactly. No dynamic/system color substitution.
internal val Paper=Color(0xFFEEE8DB)
internal val Ink=Color(0xFF29251F)
internal val ActionInk=Color(0xFF285678)
internal val Edge=Color(0xFFCFC5B4)
internal val CardPaper=Color(0xFFFFFCF4)
internal val Muted=Color(0xFF625B50)
internal val TextInk=Color(0xFF29251F)
internal val Quiet=Color(0xFFF7F2E7)

@Composable fun PaperTheme(content: @Composable () -> Unit) {
 MaterialTheme(colorScheme=lightColorScheme(primary=ActionInk,onPrimary=CardPaper,primaryContainer=Color(0xFFDCE7EE),onPrimaryContainer=ActionInk,
  secondary=Ink,onSecondary=CardPaper,secondaryContainer=Quiet,onSecondaryContainer=TextInk,
  tertiary=Color(0xFF8B591B),background=Paper,onBackground=TextInk,surface=CardPaper,onSurface=TextInk,
  surfaceVariant=Quiet,onSurfaceVariant=Muted,
  surfaceContainerLowest=CardPaper,surfaceContainerLow=Quiet,surfaceContainer=Quiet,
  surfaceContainerHigh=CardPaper,surfaceContainerHighest=Paper,surfaceTint=Color.Transparent,outline=Edge,outlineVariant=Edge),
  typography=Typography(bodyLarge=TextStyle(fontFamily=FontFamily.SansSerif,fontSize=16.sp,lineHeight=25.sp),
   bodyMedium=TextStyle(fontFamily=FontFamily.SansSerif,fontSize=14.sp,lineHeight=22.sp),
   titleLarge=TextStyle(fontFamily=FontFamily.SansSerif,fontSize=22.sp,fontWeight=FontWeight.SemiBold),
   labelLarge=TextStyle(fontFamily=FontFamily.SansSerif,fontSize=14.sp,fontWeight=FontWeight.Medium)),content=content)
}

@Composable internal fun LineIcon(name: String,description: String?=null,modifier: Modifier=Modifier.size(20.dp),color: Color=Ink) {
 val resource=when(name) {
  "bold" -> R.drawable.ic_bold
  "check" -> R.drawable.ic_check
  "close" -> R.drawable.ic_close
  "down" -> R.drawable.ic_down
  "file" -> R.drawable.ic_file
  "grid" -> R.drawable.ic_grid
  "image" -> R.drawable.ic_image
  "italic" -> R.drawable.ic_italic
  "link" -> R.drawable.ic_link
  "list" -> R.drawable.ic_list
  "maximize" -> R.drawable.ic_maximize
  "mic" -> R.drawable.ic_mic
  "minus" -> R.drawable.ic_minus
  "more" -> R.drawable.ic_more
  "pause" -> R.drawable.ic_pause
  "pencil" -> R.drawable.ic_pencil
  "pin" -> R.drawable.ic_pin
  "play" -> R.drawable.ic_play
  "plus" -> R.drawable.ic_plus
  "right" -> R.drawable.ic_right
  "search" -> R.drawable.ic_search
  "settings" -> R.drawable.ic_settings
  "stop" -> R.drawable.ic_stop
  "tick" -> R.drawable.ic_tick
  "trash" -> R.drawable.ic_trash
  "pin-filled" -> R.drawable.ic_pin_filled
  "book" -> R.drawable.ic_book
  "home" -> R.drawable.ic_home
  "heart" -> R.drawable.ic_heart
  "wallet" -> R.drawable.ic_wallet
  "plane" -> R.drawable.ic_plane
  "calendar" -> R.drawable.ic_calendar
  "star" -> R.drawable.ic_star
  "folder" -> R.drawable.ic_folder
  "inbox" -> R.drawable.ic_inbox
  "briefcase" -> R.drawable.ic_briefcase
  "bulb" -> R.drawable.ic_bulb
  "coffee" -> R.drawable.ic_coffee
  "dot" -> R.drawable.ic_dot
  "ordered" -> R.drawable.ic_ordered
  "quote" -> R.drawable.ic_quote
  "code" -> R.drawable.ic_code
  "user" -> R.drawable.ic_user
  "cloud-check" -> R.drawable.ic_cloud_check
  "cloud" -> R.drawable.ic_cloud
  "back" -> R.drawable.ic_back
  "note" -> R.drawable.ic_note
  else -> R.drawable.ic_folder
 }
 Icon(painterResource(resource),description,modifier,tint=color)
}
@Composable internal fun QuietAction(icon: String,label: String,enabled: Boolean=true,onClick: () -> Unit) {
 IconButton(onClick=onClick,enabled=enabled,modifier=Modifier.size(44.dp)) {LineIcon(icon,label,color=if(enabled) Ink else Muted.copy(alpha=.45f))}
}
@Composable internal fun PaperSearch(value: String,onChange: (String)->Unit) {
 val focus = remember { FocusRequester() }
 val keyboard = LocalSoftwareKeyboardController.current
 Surface(shape=RoundedCornerShape(6.dp),color=CardPaper,border=BorderStroke(1.dp,Edge),modifier=Modifier.fillMaxWidth().padding(horizontal=20.dp)) {
  Row(Modifier.heightIn(min=40.dp).padding(horizontal=14.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
   LineIcon("search", "搜索便签", Modifier.size(18.dp).clickable { focus.requestFocus(); keyboard?.show() }, Muted)
   BasicTextField(value,onChange,singleLine=true,textStyle=TextStyle(fontSize=14.sp,color=TextInk),cursorBrush=SolidColor(ActionInk),modifier=Modifier.weight(1f).focusRequester(focus),decorationBox={inner -> if(value.isEmpty()) Text("搜索便签",fontSize=14.sp,color=Muted);inner()})
  }
 }
}
private val PaperCorner = 5.dp

@Composable internal fun PaperTab(label: String, icon: String, color: Color) {
 val cornerPx = with(LocalDensity.current) { PaperCorner.toPx() }
 val shape = remember(cornerPx) {
  GenericShape { size, _ ->
   val shoulder = size.height * .18f
   val radius = cornerPx.coerceAtMost(minOf(size.width, size.height) / 2f)
   moveTo(radius, 0f)
   val right = size.width - shoulder
   val slope = shoulder / size.height
   lineTo(right, 0f)
   val tipRadius = radius * .4f
   lineTo(size.width - slope * tipRadius, size.height - tipRadius)
   quadraticTo(size.width, size.height, size.width - tipRadius, size.height)
   lineTo(0f, size.height)
   lineTo(0f, radius)
   arcTo(Rect(0f, 0f, radius * 2, radius * 2), 180f, 90f, false)
   close()
  }
 }
 Row(
  Modifier.widthIn(max = 172.dp).heightIn(min = 30.dp)
   .background(lerp(CardPaper, color, .40f), shape)
   .padding(start = 11.dp, end = 14.dp, top = 2.dp, bottom = 2.dp),
  verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
 ) {
  LineIcon(icon, modifier = Modifier.size(17.dp), color = TextInk)
  Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextInk,
   fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
 }
}

@Composable internal fun CategoryMenu(expanded: Boolean, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
 DropdownMenu(
  expanded = expanded, onDismissRequest = dismiss, modifier = Modifier.width(196.dp),
  shape = RoundedCornerShape(8.dp), containerColor = CardPaper, tonalElevation = 0.dp,
  shadowElevation = 3.dp, border = BorderStroke(1.dp, Edge), content = content
 )
}

@Composable internal fun CategoryMenuRow(
 label: String, icon: String, onClick: () -> Unit, selected: Boolean = false,
 group: Group? = null, count: Int? = null
) {
 Row(
  Modifier.fillMaxWidth().background(if (selected) Quiet else CardPaper)
   .clickable(onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 10.dp),
  verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
 ) {
  if (group == null) LineIcon(icon, modifier = Modifier.size(16.dp), color = Muted)
  Box(Modifier.weight(1f)) {
   if (group != null) PaperTab(label, icon, group.paperColor)
   else Text(label, color = TextInk, fontSize = 14.sp)
  }
  if (count != null) Text(count.toString(), fontSize = 12.sp, color = Muted)
  if (selected) LineIcon("tick", "已选中", Modifier.size(15.dp), ActionInk)
 }
}

internal val NoteShape = RoundedCornerShape(PaperCorner)
internal val Group.paperColor: Color get() = Color(color or 0xFF000000)
