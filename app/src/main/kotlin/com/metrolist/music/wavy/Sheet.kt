// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The one shape every sheet in Wavy uses.
 *
 * Ayush photographed three faults in the song menu on 16 Dec: it slammed open to full height with no handle in view,
 * its last row was cut off by the system navigation bar, and its rows were a circle icon inside a rounded card. He was
 * clear that the same thing must not happen anywhere else, so every sheet is built from this one panel:
 *
 *  - it opens part-way, [maxFraction] of the window, with the handle in view, so the rest is a drag away;
 *  - the body scrolls inside itself and the panel keeps clear of the system bar, so the last row can always come
 *    fully into view;
 *  - the panel is tagged "wavy-sheet" and the handle "wavy-sheet-handle", so the pre-flight can assert both at every
 *    size instead of a person having to notice.
 *
 * Rows inside a sheet use [SheetRow]: one clean row with a plain icon, never a shape inside a shape.
 */
@Composable
fun WavySheet(
    onDismiss: () -> Unit,
    maxFraction: Float = 0.62f,
    tag: String = "wavy-sheet",
    header: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sd = rememberSheetDrag(onDismiss)
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val cap = cfg.screenHeightDp.dp * maxFraction
    // the handle and the header take room off the top of the panel; the body gets what is left, never less than a row
    val bodyRoom = (cap - if (header != null) 150.dp else 60.dp).coerceAtLeast(140.dp)
    Box(Modifier.fillMaxSize().background(Color(0x99000000))
        .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onDismiss() }) {
        Column(Modifier.align(Alignment.BottomCenter).then(sd.mod).widthIn(max = 560.dp).fillMaxWidth()
            .glassPanel(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .clickable(enabled = false) { }
            .navigationBarsPadding()
            .semantics { contentDescription = tag }) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(width = 44.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))
                .semantics { contentDescription = "wavy-sheet-handle" })
            header?.invoke(this)
            Box(Modifier.heightIn(max = bodyRoom)) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp), content = content)
            }
        }
    }
}

/** One sheet row: a plain icon, the title and an optional line under it, and a hairline between rows. */
@Composable
fun SheetRow(icon: Int, title: String, sub: String? = null, danger: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(22.dp), tint = if (danger) Color(0xFFFF6B8A) else Color(0xFFE9E4EE))
            Column(Modifier.padding(start = 18.dp)) {
                Text(title, style = ts(16, FontWeight.Medium, if (danger) Color(0xFFFF6B8A) else Color.White))
                if (sub != null) Text(sub, style = ts(12, color = Color(0xFF9F98AB)))
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = 62.dp, end = 22.dp).height(1.dp).background(Color(0x14FFFFFF)))
    }
}

/** A section title inside a sheet. */
@Composable
fun SheetTitle(title: String) = Text(title, Modifier.padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 6.dp), style = ts(20, FontWeight.SemiBold))
