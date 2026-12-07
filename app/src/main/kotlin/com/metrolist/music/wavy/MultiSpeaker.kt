// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable

/** Honest guide for playing on several speakers. No hidden tricks: it says what Android allows and what works on any phone. */
@Composable
fun MultiSpeakerGuide(onBack: () -> Unit) {
    androidx.activity.compose.BackHandler { onBack() }
    val ctx = LocalContext.current
    @Composable fun h(t: String) = Text(t, Modifier.padding(20.dp, 18.dp, 20.dp, 4.dp), style = ts(17, FontWeight.SemiBold))
    @Composable fun p(t: String) = Text(t, Modifier.padding(20.dp, 2.dp), style = ts(14, color = Color(0xFFB9B2C4)))
    SPage("Play on many speakers", onBack) {
        p("A normal Android phone sends music to one Bluetooth speaker at a time. An app cannot change that. These are the ways that really work.")
        h("1. Several phones, one speaker each (works on any phone)")
        p("Use Listen together. Everyone joins the same room, each phone plays through its own speaker, and Wavy keeps them in step. Use the Sound delay slider in the room to line up a speaker that sounds late. No limit on the number of phones, up to what the free server allows.")
        h("2. Speakers that link to each other")
        p("Many speaker models have a party or multi-speaker link button. Connect your phone to one speaker, link the others to it by the speaker's own method (see its manual). Your phone volume controls all of them. This works on old and new Android. It usually needs speakers of the same maker and series.")
        h("3. Bluetooth broadcast (Auracast)")
        p("Newer phones (Android 13 and up with LE Audio) and newer speakers can broadcast to any number of speakers. Both the phone and the speakers must support it. It will not work on older phones and older speakers. Start it from your phone's Bluetooth or sound settings.")
        Text("Open Bluetooth settings", Modifier.padding(20.dp, 8.dp).clickable { try { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }, style = ts(15, FontWeight.Medium, W.Pink))
        h("Delay, honestly")
        p("Bluetooth always adds delay, usually between 100 and 300 ms depending on the speaker. It is different for each speaker, so it can not be zero. In Listen together, set the Sound delay for each phone until the speakers line up. Keep each speaker within a few metres of its own phone. Speakers placed far apart from each other also sound a little out of step, because sound in air takes about 3 ms per metre.")
        h("What is not possible")
        p("One normal phone playing to three or four different Bluetooth speakers at once, without Auracast or speaker linking, is blocked by Android itself. Wavy does not pretend otherwise.")
        Spacer(Modifier.height(40.dp))
    }
}
