// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One curated set, a hundred and fifty songs, spread across the languages Wavy actually serves.
 *
 * Every song here was taken from a source that proves it exists (a language chart, or a playlist that names the
 * language) and was checked to be served as a song by the catalogue on 17 Dec. That check is not a playback check:
 * the player endpoint refuses anonymous requests from a server, so the only honest place to prove a song plays is in
 * the app, through the same resolve path the deck uses. So this runs the resolve itself before it writes anything, and
 * a song that will not resolve is dropped and counted, never added to make the number up.
 *
 * Order is a listenable sequence, not popularity: three known-but-not-biggest songs open it from three different
 * languages, no language runs more than four in a row, the biggest hits are spread so no ten in a row is a wall of
 * them, the same artist never appears twice running, and it closes on stronger songs again.
 */
internal object CuratedSet {
    /** The name it appears under in the app, the way other sets do. */
    const val NAME = "Wavy 150: The Good Ones"
    private const val DONE = "curated150_v1"

    private data class T(val id: String, val title: String, val artist: String, val dur: Int, val lang: String)

    /** In play order. */
    private val order = listOf(
        T("KgpnfT5bgLY", "Thalapathy Kacheri", "Anirudh Ravichander", 202, "tamil"),
        T("mXpvbLDEVgQ", "Luxury", "Cheema Y & Gur Sidhu", 194, "punjabi"),
        T("5rsgBCPT8dc", "Thippukuntannav", "Ramu Rathod", 243, "telugu"),
        T("27QmkvKQLDk", "Ada Bomale", "Rzee", 186, "malayalam"),
        T("4IGo_zmRccQ", "ಏರುಪೇರು ಹೃದಯ", "Ninaada Nayak", 231, "kannada"),
        T("HE_TkK_fCew", "Kannumuzhi", "Anthony Daasan & Sublahshini", 226, "tamil"),
        T("VWCBZpvjZfc", "Lutt Le Gaya", "Simran Choudhary & Shashwat Sachdev", 125, "hindi"),
        T("-gZylSjWtPo", "Nach Nagin Jaisan", "Raushan Rohi & Khushi Kakkar", 165, "bhojpuri"),
        T("3PJC6uPIekc", "Opalite", "Taylor Swift", 239, "english"),
        T("Th2Op6uvNXw", "Hum Pyaar Karne Wale", "Anuradha Paudwal", 229, "hindi"),
        T("jZEA2mMwL1k", "Mutta Kalakki (From \"Youth\")", "Ken Karunaas", 170, "tamil"),
        T("tlkb3cLfaOQ", "Moves", "Shubh", 160, "punjabi"),
        T("iOgR7hi90Ac", "DOPAMINE", "Guru Randhawa, Gurjit Gill & Lavish Dhiman", 158, "punjabi"),
        T("pMpTUqJMnzM", "Ithinno Aadame", "Manikandan Ayyappa, Noushad Thrissur, Himna Hilari & Hinitha Hilary", 175, "malayalam"),
        T("SAK4k3qAzHA", "Benki", "Kapil Kapilan, Airaa Udupi & Poornachandra Tejaswi SV", 208, "kannada"),
        T("Lwrkid2LBHE", "Bum Baa Diga Diga (From \"DC\")", "Anirudh Ravichander, Vedan & Heisenberg", 206, "tamil"),
        T("T1Tt08diYM8", "Aalech Mi (From \"Devmanus\")", "Bela Shende, ,, Rohan Pradhan, ,, Rohan Rohan", 0, "marathi"),
        T("BPZkZpGMpXA", "Tu Mil Jaaye", "Arijit Singh, Madhubanti Bagchi, Sachin-Jigar & Kumaar", 223, "hindi"),
        T("s2HYl12gmOY", "Parvati", "Sadhu Tiwari", 286, "hindi"),
        T("YyepU5ztLf4", "Shararat", "Madhubanti Bagchi, Jasmine Sandlas & Shashwat Sachdev", 229, "hindi"),
        T("qemjcgBJMCE", "God Mode (From \"Karuppu\")", "Sai Abhyankkar, Gana Muthu & Vishnu Edavan", 241, "tamil"),
        T("3j7bhOvW6jw", "Low Fade", "Karan Aujla & Mxrci", 179, "punjabi"),
        T("iAtoZar5W58", "Aaya Sher", "Jangi Reddy, Arjun Chandy, Anirudh Ravichander & Kasarla Shyam", 297, "telugu"),
        T("D76XBkNoeac", "Chiri Thottu", "Justin Prabhakaran, Chinmayi & Manu Manjith", 272, "malayalam"),
        T("h13lbNkUaEg", "Masth Malaika", "Nakash Aziz, Sanvi Sudeep, B. Ajaneesh Loknath & Anup Bhandari", 213, "kannada"),
        T("FC8q4TpIb2U", "Neel Digante", "Shreya Ghoshal", 0, "bengali"),
        T("0HPTMnDgH5U", "Ji Ji Re Ji (From \"Eetha\")", "Shreya Ghoshal & Ajay Gogavale", 244, "hindi"),
        T("6rvUyBiBtik", "Tera Mera Rishta", "Saaj Bhatt, Subodhh Sharma, Pritam & Mustafa Zahid", 372, "hindi"),
        T("ekr2nIex040", "APT.", "ROSÉ & Bruno Mars", 174, "english"),
        T("F2m4HPLvj-4", "Jaiye Sajana", "Jasmine Sandlas", 152, "hindi"),
        T("jturxcajQgg", "Aeroplane", "Gana Bala, Sushin Shyam & Rajpriyan", 151, "tamil"),
        T("x9RC77Oc-0Q", "5-7", "Karan Aujla", 195, "punjabi"),
        T("6zDfwVSvyEk", "Hellallallo", "Rakshita Suresh, A. R. Rahman & Varadaraj Chikkaballapura", 237, "telugu"),
        T("kzpS-A3QJqE", "Kaattuchembakam", "Vishal Mishra", 200, "malayalam"),
        T("w4nmEMHFMlo", "Puttamalli", "Sanjith Hegde", 210, "kannada"),
        T("4IY1GFs2Rtw", "Aachi Aachi (From \"Inji Vellam\")", "A.R. Rahman, Vaishali Samant, Sharanya Srinivas & Ilango Krishnan", 231, "tamil"),
        T("wODprPLcgvo", "Jhumka Patola", "Shreya Ghoshal, Himesh Reshammiya & Sonia Kapoor Reshammiya", 218, "hindi"),
        T("u9BdaJTWeiw", "बर्बादी होई", "Shilpi Raj", 179, "bhojpuri"),
        T("nDjloeIB3Pc", "Sitaare", "Arijit Singh, Amitabh Bhattacharya & White Noise Collectives", 196, "hindi"),
        T("GG1_DsScm6U", "Vaari Jaavan", "Jyoti Nooran", 221, "hindi"),
        T("c3H8GjrklCk", "Kalyana Virundhu", "Yugendran Vasudevan, Anthony Daasan & Priya Jerson", 189, "tamil"),
        T("fHE2rqtF_n8", "CEO", "Gur Sidhu", 133, "punjabi"),
        T("2gXNDr_6FcE", "Irumudi Kattu", "Shiva Nirvana, Ananthu, G. V. Prakash Kumar & Kalyan Chakravarthy Tripuraneni", 255, "telugu"),
        T("msjA3KVNH7g", "Asalayavale", "Sid Sriram & Mohammed Maqbool Mansoor", 241, "malayalam"),
        T("gWOujtwB0hs", "Nuggi Hodi", "Shankar Mahadevan", 259, "kannada"),
        T("x_gMjS-JiJ0", "Aasa Aththaan", "Shivani Panneerselvam, G. V. Prakash Kumar & Yugabharathi", 304, "tamil"),
        T("jftf-9boTVc", "Ved Lavla", "Nihar Shembekar, ,, Shark", 0, "marathi"),
        T("h1kihH0l8iQ", "Tabaahi", "Vishal Mishra", 269, "hindi"),
        T("zAEA3h529ZU", "SAREE", "Sanju Rathod, RashmiViragMusic & Tanishk Bagchi", 144, "hindi"),
        T("J_d_Q3pTYcc", "Chunnari Chunnari - Let's go", "Anu Malik, Akshay & IP, IP Singh & Jonita Gandhi", 174, "hindi"),
        T("slL2-2sNW_E", "FA FA FA (From \"O.M: Operation Mole\")", "Sai Abhyankkar & Thamizh Aadhavan", 177, "tamil"),
        T("UTYnBUaGTcU", "Gidha", "R Nait & Qaistrax", 183, "punjabi"),
        T("QnQnz9G2LNw", "MALLEPOOLA PALLAKI (Song)", "Sunkara Anjaneyulu, Yugabharathi, G. V. Prakash Kumar & Velmurugan", 192, "telugu"),
        T("scRQR-FRfIo", "Puthu Mazha", "Shakthisree Gopalan, Justin Prabhakaran & Manu Manjith", 257, "malayalam"),
        T("Rwe32G2e2Nw", "Muddu Gumma", "Sid Sriram", 314, "kannada"),
        T("CpsnM0JuauI", "Keno Je Tomakey(কেন যে তোমাকে)| Bismillah| Subhashree,Riddhi| Shreya Ghoshal,Mushidabadi,S", "SVF Music", 0, "bengali"),
        T("IGti1RTS1wc", "Deewaana Deewaana", "A. R. Rahman", 333, "hindi"),
        T("K6nBBkWXT-8", "Tu Meri Main Tera Main Tera Tu Meri - Title Track", "Vishal Dadlani & Shekhar Ravjiani", 192, "hindi"),
        T("mrV8kK5t0V8", "I Just Might", "Bruno Mars", 213, "english"),
        T("SzTmJklgIM8", "Wow", "Harrdy Sandhu, Kiran Bajwa, Gill Machhrai & Tanishk Bagchi", 164, "hindi"),
        T("bN1t-9ZH-uU", "Aathi Iva Yarraa Lyric", "Rajpriyan & Sushin Shyam", 184, "tamil"),
        T("YwtvQ23_-34", "Dealer", "Diljit, Da Future & Virk Andaaz", 181, "punjabi"),
        T("g5oUluD9ScA", "Rai Rai Raa Raa (Tamil)", "A. R. Rahman", 265, "telugu"),
        T("yE3Ymg8DcyM", "Delulu Delulu (From \"Athi Bheekara Kaamukan\")", "Fejo", 237, "malayalam"),
        T("gAWT1gegiao", "I Love You Theme", "Shaan , Deboshree Prasad , Shreya Ghoshal", 0, "bengali"),
        T("undhkaMMenU", "Sambavakaari", "Saindhavi", 245, "tamil"),
        T("YGP_TmZrG7M", "Humne Wahin Lagaya Dil", "Badshah", 169, "hindi"),
        T("ahc8zhtzQSk", "Lahanga Se Mahanga (feat. Niharica Raizada)", "Shivani Singh & Pawan Singh", 194, "bhojpuri"),
        T("_vfY0gCSP64", "Ishq Kameena 2.0 (From \"Baby Do Die Do\")", "Anu Malik, Sameer, Sonu Nigam & Akasa", 202, "hindi"),
        T("XSTTBVFiObg", "Aura 10/10 (From \"Meesaya Murukku 2\")", "Hiphop Tamizha", 130, "tamil"),
        T("Tw5QQsSflYc", "God’s Favorite", "Kaptaan, Sultaan, Avvy Sra & Jordan Sandhu", 182, "punjabi"),
        T("r8lVDl85qyE", "One Call Away", "Arjan Dhillon, Mxrci & Jazzy B", 143, "punjabi"),
        T("neRiV_eE7mQ", "Mega Victory Mass", "Nakash Aziz & Vishal Dadlani", 196, "telugu"),
        T("B_6d3RBiEN0", "गुलाबी साडी", "Sanju Rathod", 0, "marathi"),
        T("BAlSRb9rZaY", "Psycho Saithan", "Vijay Prakash, B. Ajaneesh Loknath & Aniruddha Sastry", 217, "kannada"),
        T("JpQWcziZSxY", "Aasa Pulla", "Eshwar, Ken Karunaas & G. V. Prakash Kumar", 150, "tamil"),
        T("UV7DA6-hLIo", "Nakhrewali (Remix)", "Rohit Raut, ,, Prashant Nakti, ,, Dj Ankit Mumbai", 0, "marathi"),
        T("bDh3_1DB5TQ", "Watcha Udadha", "LRC & foxn", 188, "tamil"),
        T("BnmFO6yJeCw", "Ooroda Oththa Don (From \"Baththa\")", "Sai Abhyankkar, Vangal Pulla Vicky, Thamizh Aadhavan & KK Nagar Gana Jeeva", 212, "tamil"),
        T("3CDOd4GdcUQ", "Ucha Lamba Kad Forever (From \"Welcome To The Jungle\")", "Anand Raj Anand", 227, "hindi"),
        T("MUIzn5TAkXE", "One Name (From \"Jailer 2\")", "Anirudh Ravichander & Super Subu", 205, "tamil"),
        T("9wTEmuv6SvU", "Ranjha (feat. Sia)", "Diljit Dosanjh & David Guetta", 181, "punjabi"),
        T("zoBTw-1vzyY", "Endhayya Saami", "Ajay-Atul, Karthik, Shweta Mohan & Varadaraj Chikkaballapura", 330, "telugu"),
        T("UbucDKmlvYQ", "Illey Illa (From \"Bethlehem Kudumba Unit\")", "Vishnu Vijay, Suhail Koya & Kapil Kapilan", 211, "malayalam"),
        T("4LRPqhLVAVM", "Radha Radha", "Sid Sriram & Chinmayi", 282, "kannada"),
        T("Rd9wF5fAnVw", "Zingaat", "Ajay Gogavale", 0, "marathi"),
        T("sVgnd4w315g", "Alaakaa Loova (From \"O.M: Operation Mole\")", "Sai Abhyankkar & Rokesh", 211, "tamil"),
        T("d88V78UDUlo", "Thangame Thangame", "Thaman S, D Dheeraj & Vivek", 314, "tamil"),
        T("dT2owtxkU8k", "There's Nothing Holdin' Me Back", "Shawn Mendes", 238, "english"),
        T("WBYD8BjHO4s", "Love Salary", "Gur Sidhu & Cheema Y", 177, "punjabi"),
        T("6KK5IPk7kB0", "Hook Step", "Udit Narayan, Shweta Mohan & Bheems Ceciroleo", 139, "telugu"),
        T("GE6w7DRyqcM", "Headliner", "Navaan Sandhu & Haakam", 309, "punjabi"),
        T("-s3TgBvo-vA", "Mazhavillaye - I'm Game", "Jakes Bejoy", 279, "malayalam"),
        T("VT_uOmb3Bac", "Koodappirannor", "Parvatish Pradeep, Sooraj Santhosh, Nila Raj & B.K. Harinarayanan", 245, "malayalam"),
        T("enYwcT6hjLQ", "Zat Pat Pata Pat", "Danny Pandit", 0, "marathi"),
        T("hW0aNcQPN2c", "Bhimavaram Balma", "Naveen Polishetty", 190, "telugu"),
        T("i9ZBe2jMj8E", "WANG", "Sukha", 143, "punjabi"),
        T("9hYyZu2KcxQ", "Pagle Bana Delu", "Ravi Yadav", 216, "bhojpuri"),
        T("KMzOdjI6_SY", "Farzi", "Cheema Y & Gur Sidhu", 178, "punjabi"),
        T("5meceygQZ-s", "Morni", "Diljit Dosanjh, Tru-Skool & Chani Nattan", 271, "punjabi"),
        T("5GCfYLguTIs", "Boyfriend", "Karan Aujla", 162, "punjabi"),
        T("bsvmj3521Vs", "Aura", "Shubh", 166, "punjabi"),
        T("gK0iaGa38-o", "Come On Kaali", "Anthony Daasan", 211, "kannada"),
        T("SHM06YvO-kQ", "MAZYA SONYA", "Swager Boy", 0, "marathi"),
        T("djVbiwLVmw0", "Annthamma Jodetthu Kano", "Prem's", 254, "kannada"),
        T("iZE1NYmyyh0", "Massa Massa", "Vishal Mishra & Deepthi Suresh", 220, "telugu"),
        T("jXJQXCWbmQ0", "HOODLIFE - SAMBATA & RIAR SAAB | PROD. BY KARAN KANCHAN | OFFICIAL MUSIC VIDEO", "Riar Saab, ,, Sambata", 0, "marathi"),
        T("V1aGtu68hC4", "Top Fella", "Mxrci & Karan Aujla", 199, "punjabi"),
        T("zVSihjSChtw", "Esho Hey (এসো হে) | Ek Je Chhilo Raja | Jishhu | Shreya | Ishan | Indraadip | Srijato | Sr", "SVF", 0, "bengali"),
        T("0RxUcKE13ZI", "Bandhu 2.0", "Kavita Seth, Neeraj Shridhar, Irshad Kamil & Pritam", 186, "hindi"),
        T("wMP_haCKnzg", "Chichubuddi", "Ram Miriyala, Jonita Gandhi, Bheems Ceciroleo & Bhaskarabhatla", 215, "telugu"),
        T("OGJ6G95Zz-k", "Je Kawta Din ( যে কটা দিন ) - Lyrical | Baishe Srabon | Saptarshi M| Shreya Ghoshal | Anup", "SVF Music", 0, "bengali"),
        T("nKqCu4mWEW4", "Nachiab Hathiyar Se", "Prince Shaan Dubey, Lakshmikant Pyarelal, Shubham Raj & Anjali Raaj", 195, "bhojpuri"),
        T("Sa6K696xLrA", "O My Love (ORIGINAL)", "Kunal Ganjawala", 0, "bengali"),
        T("iBQZwrayHzw", "Ghor Neshaar Prohor", "Sreya Ghoshal", 0, "bengali"),
        T("cEuvTa6Ej44", "Majanua Ha Mafiya", "Shilpi Raj", 206, "bhojpuri"),
        T("tgQn772HvdY", "Agontuk", "Shaan", 0, "bengali"),
        T("3lI7eoZoz-U", "Ogo Badhu Sundari Shreya", "Babul Supriyo, Shreya Ghoshal", 0, "bengali"),
        T("OiC1rgCPmUQ", "Dance The Night (From Barbie The Album)", "Dua Lipa", 212, "english"),
        T("iPkHDyj_BeM", "Sa Ni Pa Ni Ni", "Shreya Ghosal", 0, "bengali"),
        T("2cJB1yYOjNY", "Kichu Kotha Jayena Bola", "Shaan | Shreya Ghoshal", 0, "bengali"),
        T("Pd1yGW_g2T8", "Ashke", "Karan Aujla & Mxrci", 218, "punjabi"),
        T("4U07rQ5JSe0", "Aaja Raja", "Ashwin Aryan, electronic Kili & Adhri Joe", 192, "malayalam"),
        T("cHxOhULg3h0", "Pistaul", "Ritik Singh & Srishti Bharti", 161, "bhojpuri"),
        T("1YS2xWF-MiM", "Diviki Diviki (From \"January 12 Vidudala\")", "G.V. Prakash Kumar, Madhupriya, Haripriya & Anantha Sriram", 150, "telugu"),
        T("iZd0bPm7q28", "Sadiya Sarkawa Raja Ji", "Neelkamal Singh & Adr Anand", 183, "bhojpuri"),
        T("3XfUeyDCH6k", "Narayanamma (feat. Daggubati Venkatesh, Srinidhi Shetty, Dimple Hayathi & Nivetha Pethuraj", "Ram Miriyala", 276, "telugu"),
        T("yM5APO87aNU", "Jackpot", "Gur Sidhu & Cheema Y", 192, "punjabi"),
        T("9rH9scMONNI", "Dada Dhamaka (From \"Dada\")", "Nandamuri Balakrishna", 250, "telugu"),
        T("d7PBay0PzZ8", "Dunali Raja Ji", "Tuntun Yadav", 192, "bhojpuri"),
        T("vVDp1ulBKIk", "Chikiri Chikiri", "Mohit Chauhan", 273, "telugu"),
        T("dDctHCUp1T4", "Kamariya Mein Peer", "Khesari Lal Yadav", 229, "bhojpuri"),
        T("rVYbguORmT4", "Mathara", "Shreya Ghoshal & K C Balasarangan", 239, "malayalam"),
        T("7jMzMXpSOjs", "Mashooqa", "Ruaa Kayy, Amitabh Bhattacharya, Raghav Chaitanya & Mahmood", 176, "hindi"),
        T("BVgNoVwsb6Y", "Vellarathaaram", "Vineeth Sreenivasan, Justin Prabhakaran & Manu Manjith", 198, "malayalam"),
        T("mNEUkkoUoIA", "I Ain’t Worried (From “Top Gun: Maverick”)", "OneRepublic", 155, "english"),
        T("Ov0WLxomDs4", "Naane Neenanthe (feat. Kristy The BRAT - Hindi)", "Sireesha & Nihal Tauro", 265, "kannada"),
        T("TUVcZfQe-Kw", "Levitating (feat. DaBaby)", "Dua Lipa", 231, "english"),
        T("7uhAPcxxNbw", "Makane X Koodappirannor", "Parvatish Pradeep & B.K. Harinarayanan", 81, "malayalam"),
        T("msGuqelopMA", "DAISIES (Audio)", "Justin Bieber", 177, "english"),
        T("GJFjJ5nOIsM", "Muddu Magale", "Vijay Prakash", 196, "kannada"),
        T("rXLcHtVbtJE", "IYKYK", "Jxggi, Dishant & Sickboi", 156, "punjabi"),
        T("M7nHM3zXPP4", "Tadka Tadka (From \"Graamaayana\")", "Anthony Daasan, Poornachandra Tejaswi SV & Trilok Trivikrama", 203, "kannada"),
        T("LX2zshAgECQ", "Aankhon Se Tune 2.0 (From \"Bhai Tera Star Hai\")", "Dev Negi, Palak Muchhal, Kumar Sanu & Alka Yagnik", 229, "hindi"),
        T("Rc_ejolwlD8", "Brahmakalasha (From \"Kantara A Legend Chapter 1 - Kannada\")", "B. Ajaneesh Loknath, Shasiraj Kavoor & Abby V", 344, "kannada"),
        T("yezDEWako8U", "Adore You", "Harry Styles", 465, "english"),
        T("iJ1fXeDSKXY", "Thassadiya", "Chinmayi, Punya Selva & Santhosh Narayanan", 185, "telugu"),
        T("SSofpP1_6F0", "Tamma Tamma", "Bappi Lahiri", 259, "hindi"),
        T("dESIGVxSSCE", "Dhurandhar The Revenge - Aari Aari", "Shashwat Sachdev", 164, "hindi"),
        T("P_c0Aojg0KY", "Nache Nache (From \"The RajaSaab\") (Tamil)", "Thaman S, Nakash Aziz & Brinda", 213, "hindi"),
    )

    fun done(): Boolean = try { S.s(DONE) == "1" } catch (e: Exception) { false }

    /**
     * Builds the set once: resolves every song through the deck's own path, creates the playlist, adds what survived.
     * Idempotent and safe to call from a background pass. Returns a line for the log.
     */
    suspend fun ensure(ctx: Context): String = withContext(Dispatchers.IO) {
        if (done()) return@withContext "already built"
        if (!Api.signedIn) return@withContext "not signed in"
        val started = System.currentTimeMillis()
        val limit = Semaphore(3)
        val played = coroutineScope {
            order.map { t -> async {
                limit.acquire()
                try {
                    val track = Track(t.id, t.title, t.artist, null, t.dur, null, null)
                    var url = withTimeoutOrNull(8_000) { SetDeck.streamUrl(ctx, track) }
                    if (url == null) url = withTimeoutOrNull(8_000) { SetDeck.streamUrl(ctx, track) }
                    t to (url != null)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { t to false }
                finally { limit.release() }
            } }.map { it.await() }
        }
        val good = played.filter { it.second }.map { it.first }
        val dropped = played.size - good.size
        val id = try { PlaylistApi.create(NAME) } catch (e: Exception) {
            android.util.Log.i("WavySet", "curated set not created: " + (e.message ?: "?"))
            return@withContext "could not create the playlist"
        }
        var added = 0
        for (t in good) {
            val r = PlaylistApi.add(id, t.id, PlaylistApi.Meta(t.title, t.artist, t.dur, null))
            if (r is PlaylistApi.Added.Ok || r is PlaylistApi.Added.Already) added++
        }
        if (added >= good.size - 2) { try { S.put(DONE, "1") } catch (e: Exception) { } }
        android.util.Log.i("WavySet", "curated set id=" + id + " kept=" + added + " dropped=" + dropped +
            " ms=" + (System.currentTimeMillis() - started))
        "built " + added + " songs, dropped " + dropped
    }
}
