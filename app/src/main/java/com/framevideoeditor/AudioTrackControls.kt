package com.framevideoeditor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import java.util.Locale

private val laneColors = listOf(Color(0xFF69E3C1),Color(0xFFCFABFF),Color(0xFFFFBD76),Color(0xFF73C5FF))
private fun stamp(ms: Long) = String.format(Locale.ROOT,"%d:%02d.%03d",ms/60000,ms/1000%60,ms%1000)

@Composable
internal fun AudioLane(item: AudioTrackItem, number: Int, chosen: Boolean, waveform: AudioWaveform?,
    positionUs: Double, windowUs: Long, totalUs: Long, cursor: Float, select: () -> Unit,
    jump: () -> Unit, begin: () -> Unit, move: (Long) -> Unit) {
    val ink = laneColors[(number-1) % laneColors.size]
    val totalMs = totalUs / 1000
    val startEdit by rememberUpdatedState(begin)
    val update by rememberUpdatedState(move)
    val latest by rememberUpdatedState(item)
    val choose by rememberUpdatedState(select)
    val label = "A$number · ${item.name}"
    Column(Modifier.fillMaxWidth().padding(horizontal=14.dp, vertical=3.dp)
        .background(ink.copy(alpha=if (chosen) .13f else .045f), RoundedCornerShape(7.dp))
        .border(1.dp,if (chosen) ink else Color.Transparent,RoundedCornerShape(7.dp))) {
        Row(Modifier.fillMaxWidth().clickable(onClick = select).padding(horizontal=7.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color=ink, maxLines=1, overflow=TextOverflow.Ellipsis,
                style=MaterialTheme.typography.labelMedium)
            if (item.muted || item.loop) Text(if (item.muted) "Muted " else "Loop ", style=MaterialTheme.typography.labelSmall)
            Text(stamp(item.start), Modifier.clickable(onClick=jump).padding(6.dp),
                color=ink, style=MaterialTheme.typography.labelSmall)
        }
        Canvas(Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = "Move $label" }
            .clickable(onClick=select)
            .pointerInput(item.id,windowUs,totalUs) {
                var target = 0.0
                detectHorizontalDragGestures(onDragStart = {
                    target = latest.start.toDouble()
                    startEdit()
                },onDragEnd = { choose() }) { change, delta ->
                    change.consume()
                    target = (target + delta.toDouble() / size.width.coerceAtLeast(1) * windowUs / 1000)
                        .coerceIn(0.0, (totalMs-1).coerceAtLeast(0).toDouble())
                    update(target.roundToLong())
                }
            }) {
            val origin = positionUs - windowUs/2.0
            fun px(ms: Long) = ((ms*1000.0-origin)*size.width/windowUs).toFloat().coerceIn(0f,size.width)
            val left = px(item.start)
            val right = px(item.end(totalMs))
            if (right > left) {
                drawRect(ink.copy(alpha=if (item.muted) .06f else .23f),Offset(left,0f),Size(right-left,size.height))
                drawLine(ink,Offset(left,0f),Offset(left,size.height),2.dp.toPx())
                drawLine(ink,Offset(right,0f),Offset(right,size.height),2.dp.toPx())
                val stride = 2.dp.toPx()
                var x = left
                while (x < right && waveform != null && !item.muted) {
                    val local = (origin + x / size.width * windowUs - item.start*1000).toLong().coerceAtLeast(0)
                    val a = local + item.from * 1000
                    val b = a + (stride / size.width * windowUs).toLong().coerceAtLeast(1)
                    val peak = if (item.loop) waveform.loopPeak(a,b) else waveform.peak(a,b)
                    val h = (peak * item.level(local/1000,totalMs) * size.height * .46f).coerceAtLeast(1f)
                    drawLine(ink,Offset(x,center.y-h),Offset(x,center.y+h),1.dp.toPx())
                    x += stride
                }
            }
            drawLine(Color.White,Offset(size.width*cursor,0f),Offset(size.width*cursor,size.height),1.dp.toPx())
        }
    }
}

@Composable
internal fun AudioControls(items: List<AudioTrackItem>, item: AudioTrackItem, now: Long, total: Long, preparing: Boolean,
    select: (String) -> Unit, begin: () -> Unit, update: (AudioTrackItem) -> Unit,
    split: () -> Unit, duplicate: () -> Unit, replace: () -> Unit, remove: () -> Unit) {
    var mode by remember { mutableStateOf("Volume") }
    var rename by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(item.name) }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        items.forEachIndexed { index, track ->
            FilterChip(track.id == item.id, { select(track.id) }, label = {
                Text("A${index+1} · ${track.name}",Modifier.widthIn(max=180.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
            })
        }
    }
    Text("${item.name}  ·  ${stamp(item.start)} – ${stamp(if (item.loop) total else item.start+item.length)}",
        style=MaterialTheme.typography.labelMedium)
    Text(if (item.start >= total) "Outside the video. Move this clip earlier."
        else if (item.loop) "Loops from zero. Moving or trimming switches to one play."
        else "Drag its waveform to move. Tap the time to jump.",style=MaterialTheme.typography.bodySmall)
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        for (option in listOf("Volume","Move","Trim","Fades")) {
            FilterChip(mode==option,{mode=option},label={ Text(option) })
        }
        TextButton(onClick={begin();update(item.copy(muted=!item.muted))}) { Text(if(item.muted) "Unmute" else "Mute") }
    }
    fun edit(next: AudioTrackItem) {
        begin()
        update(next)
    }
    when(mode) {
        "Volume" -> EditValue("Track volume","${(item.gain*100).roundToInt()}%",item.gain,0f..1f,begin,
            { update(item.copy(gain=it)) })
        "Move" -> {
            val limit = (total-1).coerceAtLeast(1)
            fun moved(at: Long) = item.copy(start=at.coerceIn(0,limit),loop=false)
            EditValue("Start",stamp(item.start),item.start.coerceAtMost(limit).toFloat(),0f..limit.toFloat(),begin,
                {update(moved(it.roundToLong()))})
            Row {
                TextButton(onClick={edit(moved(item.start-100))}) { Text("−0.1s") }
                TextButton(onClick={edit(moved(now))}) { Text("To playhead") }
                TextButton(onClick={edit(moved(item.start+100))}) { Text("+0.1s") }
            }
        }
        "Trim" -> {
            val min = minOf(50L,item.duration)
            fun trimmed(a: Long,b: Long) = item.copy(from=a,until=b,loop=false,
                fadeIn=minOf(item.fadeIn,b-a),fadeOut=minOf(item.fadeOut,b-a))
            if (item.until > min) EditValue("Source in",stamp(item.from),item.from.toFloat(),
                0f..(item.until-min).toFloat(),begin,{update(trimmed(it.roundToLong().coerceIn(0,item.until-min),item.until))})
            if (item.duration > item.from+min) EditValue("Source out",stamp(item.until),item.until.toFloat(),
                (item.from+min).toFloat()..item.duration.toFloat(),begin,
                {update(trimmed(item.from,it.roundToLong().coerceIn(item.from+min,item.duration)))})
            TextButton(onClick={edit(trimmed(0,item.duration))}) { Text("Reset trim") }
        }
        "Fades" -> {
            val max = (if(item.loop) total else item.length).coerceAtLeast(1)
            EditValue("Fade in",stamp(item.fadeIn),item.fadeIn.coerceAtMost(max).toFloat(),0f..max.toFloat(),begin,
                {update(item.copy(fadeIn=it.roundToLong()))})
            EditValue("Fade out",stamp(item.fadeOut),item.fadeOut.coerceAtMost(max).toFloat(),0f..max.toFloat(),begin,
                {update(item.copy(fadeOut=it.roundToLong()))})
        }
    }
    if (preparing) return
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick=split,enabled=!item.loop && now>item.start && now<item.end(total)) { Text("Split") }
        TextButton(onClick={name=item.name;rename=true}) { Text("Rename") }
        TextButton(onClick=duplicate) { Text("Duplicate") }
        TextButton(onClick=replace) { Text("Replace") }
        TextButton(onClick={edit(item.copy(loop=!item.loop,start=0,from=0,until=item.duration))},
            enabled=item.loop || (item.start==0L && item.from==0L && item.until==item.duration)) {
            Text(if(item.loop) "Stop loop" else "Loop full track")
        }
        TextButton(onClick=remove) { Text("Delete audio") }
    }
    if(rename) AlertDialog(onDismissRequest={rename=false},title={Text("Rename audio")},
        text={OutlinedTextField(name,{name=it.take(80)},singleLine=true)},
        confirmButton={TextButton(enabled=name.isNotBlank(),onClick={edit(item.copy(name=name.trim()));rename=false}){Text("Save")}},
        dismissButton={TextButton(onClick={rename=false}){Text("Cancel")}})
}
