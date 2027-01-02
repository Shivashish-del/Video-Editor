package com.framevideoeditor

import kotlin.math.roundToLong
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

@Composable
internal fun Navigator(
    clips: List<Clip>, clock: ProjectClock, selected: Int, current: Long,
    timeOnly: Boolean, dismiss: () -> Unit, jump: (Long) -> Unit
) {
    var input by remember { mutableStateOf(if (timeOnly) projectStamp(current) else "") }
    val time = parseProjectTime(input,clock.total)
    val list = rememberLazyListState(selected.coerceIn(clips.indices))
    AlertDialog(onDismissRequest = dismiss, title = {
        Text(if (timeOnly) "Go to time" else "Clips · ${clips.size}")
    }, text = {
        Column {
            OutlinedTextField(input, { if (it.length <= 18) input = it }, singleLine = true,
                label = { Text("Time · h:mm:ss.SSS") }, placeholder = { Text("2:15.500") },
                supportingText = { Text("Project end  ${projectStamp(clock.total)}") },
                isError = input.isNotBlank() && time == null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { time?.let(jump) }))
            if (!timeOnly) LazyColumn(Modifier.fillMaxWidth().heightIn(max=340.dp),state=list) {
                items(clips.size, key = { clips[it].id }) { index ->
                    val clip = clips[index]
                    val image = rememberClipFrame(clip.uri,clip.startMs)
                    val accent = MaterialTheme.colorScheme.primary
                    Row(Modifier.fillMaxWidth().background(if (index == selected) accent.copy(alpha=.14f) else Color.Transparent)
                        .clickable { jump(clock.cuts[index]) }.padding(6.dp),
                        verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(58.dp,42.dp).background(Color.DarkGray)) {
                            if (image != null) Image(image,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                        }
                        Column {
                            Text("Clip ${index+1}",color=if (index==selected) accent else MaterialTheme.colorScheme.onSurface)
                            Text("Start  ${projectStamp(clock.cuts[index])}", style=MaterialTheme.typography.labelSmall)
                            Text("Length  ${projectStamp(clock.maps[index].durationUs)}", style=MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(enabled=time!=null,onClick={ time?.let(jump) }) { Text("Go") } },
        dismissButton={ TextButton(onClick=dismiss) { Text("Close") } })
}

@Composable
internal fun OverviewBar(clock: ProjectClock, selected: Int, current: Long, center: Double, window: Long,
    jump: (Long,Boolean) -> Unit, exact: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val go by rememberUpdatedState(jump)
    @Composable fun nav(icon: ImageVector, label:String, target: Long) {
        IconButton({ go(target,true) }, Modifier.size(40.dp)) { Icon(icon,label,Modifier.size(21.dp)) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal=14.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            nav(Icons.Default.FirstPage,"Jump to start",0L)
            nav(Icons.Default.SkipPrevious,"Previous clip",clock.cuts[(selected-1).coerceAtLeast(0)])
            TextButton(onClick=exact,modifier=Modifier.height(40.dp).semantics { contentDescription="Go to time" },
                contentPadding=PaddingValues(horizontal=4.dp)) {
                Text(projectStamp(current),style=MaterialTheme.typography.labelMedium,maxLines=1)
            }
            nav(Icons.Default.SkipNext,"Next clip",clock.cuts[(selected+1).coerceAtMost(clock.maps.lastIndex)])
            nav(Icons.Default.LastPage,"Jump to end",clock.total)
        }
        Canvas(Modifier.fillMaxWidth().height(32.dp).semantics {
            contentDescription = "Project overview"
            progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(),0f..clock.total.toFloat())
            setProgress { go(it.toLong(),true); true }
        }.pointerInput(clock) {
            awaitEachGesture {
                val down = awaitFirstDown()
                fun at(x:Float) = (x.toDouble().coerceIn(0.0,size.width.toDouble())*clock.total/size.width).roundToLong()
                var target = at(down.position.x)
                var seeking = false
                try {
                    while (true) {
                        val p = awaitPointerEvent().changes.singleOrNull() ?: break
                        if (p.isConsumed || p.id != down.id) break
                        val delta = p.position-down.position
                        if (!seeking && delta.getDistance() > viewConfiguration.touchSlop) {
                            if (kotlin.math.abs(delta.y) >= kotlin.math.abs(delta.x)) break
                            seeking = true
                        }
                        if (p.changedToUp()) {
                            p.consume()
                            seeking = false
                            go(at(p.position.x),true)
                            break
                        }
                        if (seeking) {
                            p.consume()
                            target = at(p.position.x)
                            go(target,false)
                        }
                    }
                } finally {
                    if (seeking) go(target,true)
                }
            }
        }) {
            fun x(us:Double) = (size.width * us/clock.total).toFloat().coerceIn(0f,size.width)
            val top = 7.dp.toPx()
            val bottom = size.height-top
            drawRect(Color(0xFF323A47),Offset(0f,top),androidx.compose.ui.geometry.Size(size.width,bottom-top))
            val left=x(center-window/2.0)
            val right=x(center+window/2.0)
            drawRect(accent.copy(alpha=.38f),Offset(left,top),androidx.compose.ui.geometry.Size(right-left,bottom-top))
            for (cut in clock.cuts) {
                val px=x(cut.toDouble())
                drawLine(Color.Black, Offset(px,top),Offset(px,bottom),1.dp.toPx())
            }
            val head=x(current.toDouble()).coerceIn(2f,size.width.coerceAtLeast(4f)-2f)
            drawLine(accent,Offset(head,1.dp.toPx()),Offset(head,size.height-1.dp.toPx()),3.dp.toPx())
        }
    }
}
