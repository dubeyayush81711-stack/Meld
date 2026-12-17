// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * Finding an artist whose name is stored in one script when the listener types another.
 *
 * The catalogue keeps names in their own script ("இளையராஜா"), and a Latin query against that returns nothing today:
 * the server's own artist search is a plain substring match on the stored name. So the transliteration happens here, at
 * match time, on the names already on the phone. No migration, no index, works offline.
 *
 * It reads a native-script name into Latin, then matches the query against the stored name and the Latin key both, so
 * a query in either script finds the artist. Where transliteration alone cannot agree ("Anirudh" against "அனிருத்",
 * "Vineeth" against "വിനീത്") it compares consonant skeletons, which is the same tolerance the app already uses for
 * misspelled song titles.
 *
 * This is a best effort, and the picker says so when nothing matches: it searched the stored spellings only.
 */
internal object ArtistAlias {
    private class Script(val vowels: String, val vowelSounds: List<String>, val consonants: String,
                         val consonantSounds: List<String>, val signs: String, val signSounds: List<String>,
                         val virama: Char, val marks: String, val markSounds: List<String>)

    // One row per character, in the same order as the sounds. A character missing from a table is left as it is.
    private val devanagari = Script(
        vowels = "अआइईउऊऋएऐओऔऍऑ",
        vowelSounds = listOf("a", "aa", "i", "ii", "u", "uu", "ri", "e", "ai", "o", "au", "e", "o"),
        consonants = "कखगघङचछजझञटठडढणतथदधनपफबभमयरलवशषसहळक़ख़ग़ज़ड़ढ़फ़य़",
        consonantSounds = listOf("k", "kh", "g", "gh", "n", "ch", "chh", "j", "jh", "n", "t", "th", "d", "dh", "n",
            "t", "th", "d", "dh", "n", "p", "ph", "b", "bh", "m", "y", "r", "l", "v", "sh", "sh", "s", "h", "l",
            "q", "kh", "g", "z", "r", "rh", "f", "y"),
        signs = "ािीुूृेैोौॉॅ",
        signSounds = listOf("a", "i", "ii", "u", "uu", "ri", "e", "ai", "o", "au", "o", "e"),
        virama = '\u094D', marks = "ंँः", markSounds = listOf("n", "n", "h"))

    private val gurmukhi = Script(
        vowels = "ਅਆਇਈਉਊਏਐਓਔ",
        vowelSounds = listOf("a", "aa", "i", "ii", "u", "uu", "e", "ai", "o", "au"),
        consonants = "ਕਖਗਘਙਚਛਜਝਞਟਠਡਢਣਤਥਦਧਨਪਫਬਭਮਯਰਲਵਸ਼ਸਹਖ਼ਗ਼ਜ਼ਫ਼ੜ",
        consonantSounds = listOf("k", "kh", "g", "gh", "n", "ch", "chh", "j", "jh", "n", "t", "th", "d", "dh", "n",
            "t", "th", "d", "dh", "n", "p", "ph", "b", "bh", "m", "y", "r", "l", "v", "sh", "s", "h", "kh", "g", "z",
            "f", "r"),
        signs = "ਾਿੀੁੂੇੈੋੌ",
        signSounds = listOf("a", "i", "ii", "u", "uu", "e", "ai", "o", "au"),
        virama = '\u0A4D', marks = "ੰਃ", markSounds = listOf("n", "h"))

    private val tamil = Script(
        vowels = "அஆஇஈஉஊஎஏஐஒஓஔ",
        vowelSounds = listOf("a", "aa", "i", "ii", "u", "uu", "e", "e", "ai", "o", "o", "au"),
        consonants = "கஙசஞடணதநபமயரலவழளறனஜஷஸஹ",
        consonantSounds = listOf("k", "n", "ch", "n", "t", "n", "t", "n", "p", "m", "y", "r", "l", "v", "zh", "l",
            "r", "n", "j", "sh", "s", "h"),
        signs = "ாிீுூெேைொோௌ",
        signSounds = listOf("a", "i", "ii", "u", "uu", "e", "e", "ai", "o", "o", "au"),
        virama = '\u0BCD', marks = "ஃ", markSounds = listOf("h"))

    private val telugu = Script(
        vowels = "అఆఇఈఉఊఋఎఏఐఒఓఔ",
        vowelSounds = listOf("a", "aa", "i", "ii", "u", "uu", "ri", "e", "e", "ai", "o", "o", "au"),
        consonants = "కఖగఘఙచఛజఝఞటఠడఢణతథదధనపఫబభమయరలవశషసహళ",
        consonantSounds = listOf("k", "kh", "g", "gh", "n", "ch", "chh", "j", "jh", "n", "t", "th", "d", "dh", "n",
            "t", "th", "d", "dh", "n", "p", "ph", "b", "bh", "m", "y", "r", "l", "v", "sh", "sh", "s", "h", "l"),
        signs = "ాిీుూెేైొోౌ",
        signSounds = listOf("a", "i", "ii", "u", "uu", "e", "e", "ai", "o", "o", "au"),
        virama = '\u0C4D', marks = "ం", markSounds = listOf("n"))

    private val kannada = Script(
        vowels = "ಅಆಇಈಉಊಋಎಏಐಒಓಔ",
        vowelSounds = listOf("a", "aa", "i", "ii", "u", "uu", "ri", "e", "e", "ai", "o", "o", "au"),
        consonants = "ಕಖಗಘಙಚಛಜಝಞಟಠಡಢಣತಥದಧನಪಫಬಭಮಯರಲವಶಷಸಹಳ",
        consonantSounds = listOf("k", "kh", "g", "gh", "n", "ch", "chh", "j", "jh", "n", "t", "th", "d", "dh", "n",
            "t", "th", "d", "dh", "n", "p", "ph", "b", "bh", "m", "y", "r", "l", "v", "sh", "sh", "s", "h", "l"),
        signs = "ಾಿೀುೂೆೇೈೊೋೌ",
        signSounds = listOf("a", "i", "ii", "u", "uu", "e", "e", "ai", "o", "o", "au"),
        virama = '\u0CCD', marks = "ಂ", markSounds = listOf("n"))

    private val malayalam = Script(
        vowels = "അആഇഈഉഊഋഎഏഐഒഓഔ",
        vowelSounds = listOf("a", "aa", "i", "ii", "u", "uu", "ri", "e", "e", "ai", "o", "o", "au"),
        // the last six are the chillu letters: a final consonant with no vowel, which is how most Malayalam names end
        consonants = "കഖഗഘങചഛജഝഞടഠഡഢണതഥദധനപഫബഭമയരലവശഷസഹളഴറൻർൽൾൺൿ",
        consonantSounds = listOf("k", "kh", "g", "gh", "n", "ch", "chh", "j", "jh", "n", "t", "th", "d", "dh", "n",
            "t", "th", "d", "dh", "n", "p", "ph", "b", "bh", "m", "y", "r", "l", "v", "sh", "sh", "s", "h", "l", "zh", "r",
            "n", "r", "l", "l", "n", "k"),
        signs = "ാിീുൂൃെേൈൊോൌ",
        signSounds = listOf("a", "i", "ii", "u", "uu", "ri", "e", "e", "ai", "o", "o", "au"),
        virama = '\u0D4D', marks = "ം", markSounds = listOf("n"))

    private val bengali = Script(
        vowels = "অআইঈউঊঋএঐওঔ",
        vowelSounds = listOf("a", "aa", "i", "ii", "u", "uu", "ri", "e", "oi", "o", "ou"),
        consonants = "কখগঘঙচছজঝঞটঠডঢণতথদধনপফবভমযরলশষসহড়ঢ়য়",
        consonantSounds = listOf("k", "kh", "g", "gh", "n", "ch", "chh", "j", "jh", "n", "t", "th", "d", "dh", "n",
            "t", "th", "d", "dh", "n", "p", "ph", "b", "bh", "m", "j", "r", "l", "sh", "sh", "s", "h", "r", "rh", "y"),
        signs = "ািীুূৃেৈোৌ",
        signSounds = listOf("a", "i", "ii", "u", "uu", "ri", "e", "oi", "o", "ou"),
        virama = '\u09CD', marks = "ংঁঃ", markSounds = listOf("n", "n", "h"))

    private val scripts = listOf(tamil, telugu, kannada, malayalam, bengali, devanagari, gurmukhi)

    /** A consonant followed by a nukta is one letter: য + ় is য়, ড + ় is ড়. Folded before transliterating. */
    private fun precompose(name: String): String {
        val pairs = mapOf(
            "\u09AF\u09BC" to "\u09DF", "\u09A1\u09BC" to "\u09DC", "\u09A2\u09BC" to "\u09DD",
            "\u0915\u093C" to "\u0958", "\u0916\u093C" to "\u0959", "\u0917\u093C" to "\u095A",
            "\u091C\u093C" to "\u095B", "\u0921\u093C" to "\u095C", "\u0922\u093C" to "\u095D",
            "\u092B\u093C" to "\u095E", "\u092F\u093C" to "\u095F",
        )
        var out = name
        for ((k, v) in pairs) out = out.replace(k, v)
        return out
    }

    /** Latin reading of a name. Latin parts are kept as they are; native parts are transliterated. */
    fun latin(raw: String): String {
        val name = precompose(raw)
        val out = StringBuilder(name.length * 2)
        var i = 0
        while (i < name.length) {
            val ch = name[i]
            val script = scripts.firstOrNull { s ->
                s.vowels.indexOf(ch) >= 0 || s.consonants.indexOf(ch) >= 0 || s.signs.indexOf(ch) >= 0 ||
                    s.marks.indexOf(ch) >= 0 || ch == s.virama
            }
            if (script == null) { out.append(ch); i++; continue }
            val v = script.vowels.indexOf(ch)
            if (v >= 0) { out.append(script.vowelSounds[v]); i++; continue }
            val c = script.consonants.indexOf(ch)
            if (c >= 0) {
                out.append(script.consonantSounds[c])
                // a consonant carries an inherent "a" unless a sign or the virama follows it
                val next = name.getOrNull(i + 1)
                if (next != null && next != script.virama && script.signs.indexOf(next) < 0 && script.marks.indexOf(next) < 0) out.append('a')
                i++
                continue
            }
            val s = script.signs.indexOf(ch)
            if (s >= 0) { out.append(script.signSounds[s]); i++; continue }
            val m = script.marks.indexOf(ch)
            if (m >= 0) { out.append(script.markSounds[m]); i++; continue }
            i++ // the virama itself: it only suppressed the inherent vowel above
        }
        return out.toString()
    }

    /** Case, punctuation and spacing folded away, so both sides compare on the same letters. */
    fun fold(x: String): String = java.text.Normalizer.normalize(x.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun compact(x: String): String = x.replace(" ", "")

    /**
     * The consonant skeleton: what survives transliteration differences ("Anirudh" and "அனிருத்" both read "nrt").
     * Vowels and aspiration are dropped, and the letters that Indic scripts and English spell several ways are folded.
     */
    fun skeleton(x: String): String {
        val f = fold(x)
        val out = StringBuilder(f.length)
        var i = 0
        while (i < f.length) {
            val two = if (i + 1 < f.length) f.substring(i, i + 2) else ""
            val three = if (i + 2 < f.length) f.substring(i, i + 3) else ""
            val take = when {
                three == "chh" -> 3
                two in setOf("kh", "gh", "ch", "jh", "th", "dh", "ph", "bh", "sh", "zh", "rh", "ng", "ny") -> 2
                else -> 1
            }
            val unit = if (take > 1) f.substring(i, i + take) else f[i].toString()
            val letter = when (unit) {
                "k", "kh", "g", "gh", "q", "c" -> 'k'
                "j", "jh", "z", "ch", "chh" -> 'j'
                "t", "th", "d", "dh" -> 't'
                "p", "ph", "b", "bh", "f" -> 'p'
                "s", "sh" -> 's'
                "n", "ng", "ny", "m" -> 'n'
                "r", "rh" -> 'r'
                "l" -> 'l'
                "v", "w" -> 'v'
                "y" -> 'y'
                "h" -> ' '
                else -> if (unit[0].isLetter() && unit[0] !in "aeiou") unit[0] else ' '
            }
            if (letter != ' ') out.append(letter)
            i += take
        }
        // "m" is a consonant of its own only at the start of a syllable; folded into n elsewhere, which is what
        // transliteration of an anusvara does anyway
        val raw = out.toString()
        val collapsed = StringBuilder(raw.length)
        for (ch in raw) if (collapsed.isEmpty() || collapsed.last() != ch) collapsed.append(ch)
        return collapsed.toString()
    }

    /**
     * Does this artist answer to this query? Both the stored spelling and the Latin reading are tried, so a query in
     * either script finds the artist, and the skeleton comparison catches the romanizations that disagree letter by
     * letter.
     */
    fun matches(query: String, name: String): Boolean {
        val q = fold(query)
        if (q.isEmpty()) return true
        val n = fold(name)
        if (n.isNotEmpty() && (n.contains(q) || compact(n).contains(compact(q)))) return true
        val l = fold(latin(name))
        if (l.isEmpty()) return false
        if (l.contains(q) || compact(l).contains(compact(q))) return true
        // every word the listener typed has to appear, in either spelling
        val words = q.split(' ').filter { it.length > 1 }
        if (words.isNotEmpty() && words.all { w -> l.contains(w) || n.contains(w) }) return true
        val sk = skeleton(q)
        val sl = skeleton(l)
        return sk.length >= 3 && (sl == sk || sl.contains(sk))
    }

    /** True when the name is written in a script this file can read, so the picker can say what it searched. */
    fun native(name: String): Boolean = name.any { ch -> scripts.any { it.vowels.indexOf(ch) >= 0 || it.consonants.indexOf(ch) >= 0 } }
}
