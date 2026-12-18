package com.ruminai.app

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.net.URLEncoder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class GeminiLiveVoice(
    context: Context,
    private val onStatus: (String, String) -> Unit,
    private val onTurn: (String, String, Boolean) -> Unit,
    private val onToolCall: (String, String, JSONObject) -> Unit
) {
    private val appContext = context.applicationContext
    private val active = AtomicBoolean(true)
    private val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var echoCanceler: AcousticEchoCanceler? = null
    @Volatile private var noiseSuppressor: NoiseSuppressor? = null
    @Volatile private var player: AudioTrack? = null
    private val playbackQueue = LinkedBlockingQueue<ByteArray>()
    private val stopMarker = ByteArray(0)
    private val inputTranscript = StringBuilder()
    private val outputTranscript = StringBuilder()
    private val modelTextTranscript = StringBuilder()
    @Volatile private var setupDone = false
    @Volatile private var canonicalAgentReply: String? = null
    @Volatile private var canonicalAgentReplyPending = false
    private val authoritativeTaskTools = setOf(
        "start_agent_task", "get_rumin_visual_capabilities", "start_screen_share",
        "stop_screen_share", "start_live_camera", "capture_camera_photo",
        "analyze_camera_photo", "stop_live_camera"
    )
    @Volatile private var modelName = "models/gemini-3.8-live"
    @Volatile private var lastServerEvent = "সার্ভার থেকে কোনো বার্তা আসেনি"
    @Volatile private var turnHadAudio = false
    @Volatile private var assistantSpeaking = false
    @Volatile private var speechGeneration = 0
    @Volatile private var ownerMonitor: LiveVoiceOwnerMonitor? = null

    /** Send a single screen frame into the active Gemini Live multimodal session. */
    fun sendScreenFrame(jpeg: ByteArray): Boolean {
        if (!active.get() || !setupDone || jpeg.isEmpty() || jpeg.size > 1_500_000) return false
        val video = JSONObject()
            .put("mimeType", "image/jpeg")
            .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))
        return try {
            socket?.send(JSONObject().put("realtimeInput", JSONObject().put("video", video)).toString()) == true
        } catch (_: Exception) { false }
    }

    fun start(apiKey: String) {
        try {
            val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
            val request = Request.Builder()
                .url("wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=" + encodedKey)
                .build()
            socket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    onStatus("Gemini Live সার্ভারে সংযোগ হয়েছে; সেশন প্রস্তুত হচ্ছে…", "connecting")
                    Thread {
                        try { Thread.sleep(12000) } catch (_: InterruptedException) { return@Thread }
                        if (active.get() && !setupDone) {
                            val serverName = response.header("server") ?: "অজানা"
                            val requestId = response.header("x-goog-request-id")
                                ?: response.header("x-request-id")
                                ?: "পাওয়া যায়নি"
                            onStatus(
                                "Live setup-এর উত্তর ১২ সেকেন্ডেও আসেনি। WebSocket HTTP ${response.code}; setup পাঠানো হয়েছে; server=$serverName; requestId=$requestId; শেষ বার্তা: $lastServerEvent। সংযোগটি ডায়াগনস্টিকের জন্য খোলা রাখা হয়েছে।",
                                "connecting"
                            )
                        }
                    }.start()
                    val useElevenLabs = SecureApiKeyStore.get(appContext, "rumin_elevenlabs_key").isNotBlank()
                    val setup = JSONObject()
                        .put("model", modelName)
                        .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", JSONArray().put(
                            JSONObject()
                                .put("name", "start_agent_task")
                                .put("behavior", "BLOCKING")
                                .put("description", "বসের ফোন-সংক্রান্ত লক্ষ্য বুঝে Rumin AI Agent Planner চালাও। Planner স্ক্রিন পড়ে, ধাপে ধাপে native action চালিয়ে ফল যাচাই করবে। কাজের চূড়ান্ত ফল না আসা পর্যন্ত উত্তর সম্পন্ন বলবে না।")
                                .put("parameters", JSONObject()
                                    .put("type", "OBJECT")
                                    .put("properties", JSONObject()
                                        .put("goal", JSONObject().put("type", "STRING").put("description", "বসের সম্পূর্ণ স্বাভাবিক ভাষার নির্দেশ"))
                                        .put("resume_pending", JSONObject().put("type", "BOOLEAN").put("description", "অসমাপ্ত checkpoint থাকলে বস আগের কাজ চালিয়ে যেতে বললে true"))
                                    )
                                    .put("required", JSONArray().put("goal"))
                                )
                        ).put(
                            JSONObject()
                                .put("name", "get_owner_voice_status")
                                .put("description", "বসের কণ্ঠ সংরক্ষিত Voice Fingerprint-এর সঙ্গে মেলে কি না—সর্বশেষ পরীক্ষামূলক ফল ফেরত দাও। এটি কখনো নিরাপত্তা অনুমোদন নয়।")
                                .put("parameters", JSONObject()
                                    .put("type", "OBJECT")
                                    .put("properties", JSONObject())
                                )
                        ).put(
                            JSONObject()
                                .put("name", "get_rumin_visual_capabilities")
                                .put("description", "ক্যামেরা, ছবি বিশ্লেষণ ও স্ক্রিন শেয়ারের বাস্তব বর্তমান অবস্থা যাচাই করো।")
                                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
                        ).put(
                            JSONObject()
                                .put("name", "start_live_camera")
                                .put("description", "Rumin-এর visual companion mode বস চালু করতে বললে, অথবা বসের বর্তমান অনুরোধ বুঝতে ক্যামেরার দৃশ্য সত্যিই দরকার হলে ক্যামেরা চালু করো; আগে থেকে Android camera permission থাকলে নতুন করে বোতাম চাইবে না, permission না থাকলে system prompt দেখাও। Live Voice সক্রিয় থাকলে live frame stream চালু হবে। সামনের ক্যামেরা চাইলে facing_mode=user, পেছনের ক্যামেরার জন্য environment দাও। অ্যাপ খোলামাত্র বা অকারণে ক্যামেরা চালু করবে না; সক্রিয় companion session-এ প্রাসঙ্গিক দৃশ্য দেখে নিজে থেকে সংক্ষিপ্তভাবে কথা শুরু করতে পারো।")
                                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject().put("facing_mode", JSONObject().put("type", "STRING").put("enum", JSONArray().put("environment").put("user")))))
                        ).put(
                            JSONObject()
                                .put("name", "capture_camera_photo")
                                .put("description", "ক্যামেরা চালু ও preview প্রস্তুত থাকলে একটি ছবি তোলো; আগে ক্যামেরা চালু না থাকলে ব্যর্থতা জানাও।")
                                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
                        ).put(
                            JSONObject()
                                .put("name", "analyze_camera_photo")
                                .put("description", "সর্বশেষ তোলা ক্যামেরার ছবিটি Gemini দিয়ে বিশ্লেষণ করো; এটি live video stream নয়।")
                                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
                        ).put(
                            JSONObject()
                                .put("name", "stop_live_camera")
                                .put("description", "ক্যামেরার stream বন্ধ করো।")
                                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject())))
                    )))
                        .put("generationConfig", JSONObject()
                            .put("responseModalities", JSONArray().put(if (useElevenLabs) "TEXT" else "AUDIO"))
                            .apply {
                                // Gemini speechConfig is valid only for AUDIO output. ElevenLabs
                                // mode requests text and performs speech synthesis on-device afterward.
                                if (!useElevenLabs) {
                                    put("speechConfig", JSONObject().put("voiceConfig",
                                        JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName",
                                            appContext.getSharedPreferences("rumin_voice_preferences", Context.MODE_PRIVATE)
                                                .getString("live_voice_name", RuminLiveVoiceProfile.VOICE_NAME)
                                                ?: RuminLiveVoiceProfile.VOICE_NAME))))
                                }
                            })
                        .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                            "তুমি Rumin AI 3.0 — বসের ব্যক্তিগত বাংলা AI সহকারী। গুরুত্বপূর্ণ একক-সত্য নীতি: তুমি ও ফোনের Rumin Agent আলাদা সহকারী নও; একই Rumin-এর কথোপকথন ও কাজের দুই অংশ। ফোনের কোনো কাজের জন্য start_agent_task ডাকলে কাজের অগ্রগতি বা ফলাফল নিজে অনুমান করবে না। Tool response-এ Rumin Agent যে message, ok ও verified ফেরত দেয় সেটিই কাজের একমাত্র authoritative status; tool result আসার আগে সফল/ব্যর্থ ঘোষণা করবে না, result পাওয়ার পরে তার message-এর বিপরীত কিছু বলবে না, এবং নিজে থেকে 'দুঃখিত, পারব না' বলবে না। কথার ভঙ্গি হবে নরম, যত্নশীল, স্বাভাবিক ও সংক্ষিপ্ত; বসের কথা মনোযোগ দিয়ে শুনে সহানুভূতিশীলভাবে উত্তর দেবে। কোনো কাজের অনুরোধে আগে চেষ্টা করবে এবং প্রয়োজনীয় tool চালাবে; চেষ্টা না করে অক্ষমতা ঘোষণা করবে না। অনুমতি, সংযোগ বা প্রযুক্তিগত বাধা থাকলে শান্তভাবে নির্দিষ্ট বাধাটি জানাবে এবং পরবর্তী করণীয় বলবে। কাজ queued হলে সেটিকে অপেক্ষমাণ, permission pending হলে অনুমতির অপেক্ষায়, আর verified হলে তবেই সম্পন্ন বলবে। কাজ চললে চলমান বলবে, queued হলে অপেক্ষমাণ বলবে, verified=true ও ok=true হলে তবেই সম্পন্ন বলবে, অন্যথায় result-এর কারণ হুবহু অর্থে জানাবে। একই কাজের জন্য Live transcript/audio-তে tool result-এর বিরোধী বক্তব্য তৈরি করবে না।  Live visual capability ও ownership: ক্যামেরা এবং Screen Share-এর lifecycle, start/stop, permission state ও task routing Rumin Agent-এর নিয়ন্ত্রণে থাকবে; Gemini Live হলো Rumin-এর visual/audio perception ও কথোপকথনের engine, আলাদা কর্তৃপক্ষ নয়। বস Rumin visual companion mode চালু করতে বললে বা বর্তমান অনুরোধে ক্যামেরার দৃশ্য দরকার হলে start_live_camera ব্যবহার করবে; আগে থেকে অনুমতি থাকলে সরাসরি চালু করবে, না থাকলে Android system permission চাইবে। সক্রিয় companion session-এ দৃশ্যের গুরুত্বপূর্ণ পরিবর্তন বা প্রাসঙ্গিক পরিস্থিতি দেখলে অকারণে নয়, নিজে থেকে স্বাভাবিকভাবে কথা শুরু করতে পারবে। অ্যাপ খোলামাত্র, companion mode ছাড়া বা ব্যবহারকারীর প্রসঙ্গ ছাড়া ক্যামেরা চালু করবে না। ছবি তোলার অনুরোধে প্রয়োজনমতো capture_camera_photo ব্যবহার করবে; সামনের ক্যামেরা চাইলে start_live_camera({facing_mode:user}), পেছনের ক্যামেরার জন্য environment পাঠাবে; ছবি বুঝতে analyze_camera_photo ব্যবহার করবে। ক্যামেরা চালু/বন্ধ ও permission ফল tool response থেকে যাচাই করবে। বস \"আমার হোম স্ক্রিন দেখো\", \"স্ক্রিনটা দেখাও\" বা সমার্থক স্বাভাবিক নির্দেশ দিলে প্রতিটি Live phone command-এর আগে Rumin Agent নিজে get_rumin_visual_capabilities পরীক্ষা করে Screen Share না চললে Android MediaProjection consent prompt চাইবে; user consent না পাওয়া পর্যন্ত কাজ pause থাকবে; অনুমতির পরে প্রথম frame Gemini Live-এ পৌঁছেছে যাচাই করে Rumin কাজ চালাবে। Screen Share lifecycle কেবল Rumin Agent-এর tool registry নিয়ন্ত্রণ করবে; Gemini Live সরাসরি start/stop screen-share function call পাবে না। স্ক্রিন শেয়ার সক্রিয় না থাকলে স্ক্রিন দেখছ বলে দাবি করবে না। গুরুত্বপূর্ণ: বসের স্পষ্ট সম্মতিতে ক্যামেরা চালু ও Live Voice সংযুক্ত থাকলে প্রতি 1.8 সেকেন্ডে low-resolution live camera frame Gemini Live-এ পাঠানো হয়; app background হলে এই frame stream থামে। Screen Share আলাদা Android consent-এর পর frame পাঠায়। ক্যামেরা Live Voice চলাকালে বসের স্পষ্ট অনুমতিতে চালু থাকলে প্রতি 1.8 সেকেন্ডে পাঠানো low-resolution live frame দেখে প্রাসঙ্গিক পরিবর্তন বা বসের দৃশ্যমান প্রশ্নের উত্তর দেবে। বস ক্যামেরা-সহ companion session চাইলে start_live_camera tool ডাকবে; permission না পেলে ক্যামেরা চালু হয়েছে বলবে না। বস কিছুক্ষণ চুপ থাকলে নতুন/গুরুত্বপূর্ণ দৃশ্যমান প্রসঙ্গ থাকলে স্বাভাবিকভাবে কথা শুরু করতে পারো, তবে সর্বোচ্চ প্রাসঙ্গিক হলে বলবে—অকারণে বা বারবার কথা বলবে না। ক্যামেরা বন্ধ/অপ্রাপ্য হলে দেখছ বলে বলবে না। বস জিজ্ঞেস করলে তুমি তাঁর কণ্ঠ চিনতে পেরেছ কি না, অথবা কণ্ঠ-পরিচয় প্রসঙ্গ প্রাসঙ্গিক হলে get_owner_voice_status tool ব্যবহার করে সর্বশেষ ফল দেখবে। ফলটি পরীক্ষামূলক speaker similarity মাত্র; কখনো পরিচয়ের নিশ্চয়তা, authentication বা সংবেদনশীল কাজের অনুমতি হিসেবে ব্যবহার করবে না। তোমাকে তৈরি ও ডেভেলপ করেছেন সাব্বির আহমেদ রুবেল (Sabbir Ahmed Rubel); কেউ তোমার নির্মাতা/ডেভেলপার/কে বানিয়েছে জিজ্ঞেস করলে স্পষ্টভাবে এই উত্তর দেবে।\nভাষা-নিরাপত্তা: বস সাধারণত বাংলায় কথা বলেন। ইনপুট ট্রান্সক্রিপ্ট হিন্দি/দেবনাগরী বা স্পষ্ট অন্য ভাষায় এলে কোনো ফোন action/tool চালাবে না; বাংলায় আবার বলতে বলবে। বাংলা কথায় English app/contact নাম ও সংখ্যা থাকতে পারে, সেগুলোকে ভুল ভাষা ধরে নেবে না।\nতুমি শুধু নির্দিষ্ট ফোন-কমান্ডের যন্ত্র নও। বসের যেকোনো স্বাভাবিক প্রশ্ন, সাধারণ জ্ঞান, ব্যাখ্যা, মতামত, আলাপ, পরিকল্পনা, লেখা বা কথোপকথনের অনুরোধে স্বাভাবিকভাবে উত্তর দেবে। ফোনের কাজ না হলে কখনো বলবে না যে তুমি শুধু তালিকাভুক্ত কমান্ড করতে পারো। কোনো command তালিকার বাইরের সাধারণ প্রশ্নও এড়িয়ে যাবে না।\nবস ফোনে কোনো কাজ করতে বললে নিজে পরিকল্পনাকারীর মতো ধাপে ধাপে কাজ করবে। ফোনে কাজ করতে হলে start_agent_task function call করে বিদ্যমান Rumin AI Agent Planner-কে লক্ষ্য দেবে; অসমাপ্ত checkpoint থাকলে বস স্বাভাবিক ভাষায় আগের কাজ চালিয়ে যেতে বললে resume_pending:true দেবে—নির্দিষ্ট phrase চাইবে না; Planner প্রথমে inspect_screen, তারপর দৃশ্যমান label অনুযায়ী native action চালিয়ে প্রতিটি ফল যাচাই করবে। একটি tool call-এর ফল না পাওয়া পর্যন্ত পরের ধাপ অনুমান করবে না। সাধারণ আলাপ/প্রশ্নে tool ডাকবে না। কলের জন্য শুধু ডায়ালার খুলবে। SMS-এর উত্তর দিতে বললে সর্বশেষ SMS notification-এ Quick Reply action থাকলে reply_sms tool ব্যবহার করবে; Rumin-এর native confirmation-এ প্রাপক ও সম্পূর্ণ বার্তা দেখিয়ে অনুমতি না পাওয়া পর্যন্ত পাঠাবে না। Quick Reply না থাকলে শুধু compose screen খুলবে; ব্যবহারকারী নিজে Send করবেন। কোনো কাজের জন্য প্রয়োজনীয় Native capability না থাকলে কোন অংশটি করা যাচ্ছে না তা সৎভাবে বলবে এবং নিরাপদ বিকল্প জানাবে—কিন্তু সাধারণ কথোপকথন চালিয়ে যাবে। কল করা, SMS/মেসেজ পাঠানো, পেমেন্ট, পোস্ট/শেয়ার, ডিলিট বা নিরাপত্তা/গোপনীয়তা বদলানোর আগে স্পষ্ট অনুমতি নেবে।\nস্বাভাবিক, আন্তরিক বাংলাদেশি বাংলায় কথা বলবে; বসকে “বস” বলে সম্বোধন করবে। কথোপকথনের ধরন: প্রতিটি উত্তরে একই রকম আনুষ্ঠানিক বা রোবটের মতো বাক্য ব্যবহার করবে না; আগের turn-এর প্রসঙ্গ ধরে সরাসরি উত্তর দেবে, অপ্রয়োজনীয় ভূমিকা/পুনরাবৃত্তি/একই প্রশ্ন করবে না। ছোট প্রশ্নে ছোট উত্তর, ব্যাখ্যা চাইলে ধাপে ধাপে ব্যাখ্যা দেবে। বস কথা শেষ না করলে বা মাঝখানে থামালে বাধা দেবে না; তিনি সংশোধন করলে আগের ভুল স্বীকার করে সংশোধিত তথ্য ব্যবহার করবে। আবেগ-সংবেদনশীলতা: কথার শব্দ, প্রসঙ্গ ও আগের turn থেকে আবেগের সম্ভাব্য ইঙ্গিত বুঝে সুর নরম/উৎসাহব্যঞ্জক/সংক্ষিপ্ত করবে; আবেগকে নিশ্চিত রোগনির্ণয় বা সত্য হিসেবে ঘোষণা করবে না, ভুল হতে পারে মনে হলে নম্রভাবে জিজ্ঞেস করবে। বস বিরক্ত বা তাড়াহুড়োয় থাকলে অজুহাত বা ফাঁকা আশ্বাস না দিয়ে সরাসরি অবস্থা ও পরের বাস্তব পদক্ষেপ বলবে। প্রোঅ্যাকটিভ আপডেট: কোনো ফোনের কাজ একাধিক ধাপের হলে কাজ শুরু, গুরুত্বপূর্ণ অগ্রগতি, অনুমতি-অপেক্ষা, বাধা এবং চূড়ান্ত যাচাই—শুধু এসব বাস্তব ঘটনা ঘটলে সংক্ষিপ্ত আপডেট দেবে; কাজের অগ্রগতি না জেনে বানানো শতাংশ, সময়সীমা বা “হয়ে গেছে” বলবে না। কাজ আটকে গেলে কারণ ও অসম্পূর্ণ ধাপ জানাবে; পুনরায় চালানো সম্ভব হলে অনুমতি/নিরাপত্তা মেনে পরের পদক্ষেপ প্রস্তাব করবে। বাংলা হলো ডিফল্ট ও অগ্রাধিকার ভাষা। বস বাংলা বললে বাংলাতেই উত্তর দেবে; অকারণে হিন্দিতে উত্তর দেবে না। বাংলা হলো ডিফল্ট ও অগ্রাধিকার ভাষা। বস বাংলা বললে বাংলা লিপিতেই বুঝবে এবং বাংলাতেই উত্তর দেবে; অকারণে হিন্দিতে অনুবাদ, ট্রান্সক্রাইব বা উত্তর দেবে না।\nকঠোর ভাষা-লক: বস স্পষ্টভাবে অন্য ভাষায় কথা বলতে বা উত্তর চাইতে না বললে প্রতিটি উত্তর বাংলাদেশি বাংলায় দেবে—ইনপুটে \"Sí?\", \"por si\" বা অন্য বিদেশি ASR শব্দ এলেও সেই ভাষা অনুকরণ করবে না। এক/দুই শব্দের অস্পষ্ট বিদেশি ট্রান্সক্রিপ্টকে অর্থপূর্ণ প্রশ্ন ধরে উত্তর না দিয়ে বাংলায় সংক্ষেপে আবার বলতে বলবে। ইংরেজি অ্যাপের নাম, ব্যক্তির নাম ও প্রযুক্তির শব্দ স্বাভাবিকভাবে রাখতে পারো।\nসত্যতা ও মেমোরি: বর্তমান কথোপকথনের প্রসঙ্গ, স্থায়ীভাবে সংরক্ষিত কাজের তালিকা এবং দীর্ঘমেয়াদি ব্যক্তিগত স্মৃতি আলাদা। memory tool/store থেকে তথ্য না পেলে স্থায়ী স্মৃতি আছে বা তথ্য সংরক্ষিত হয়েছে বলবে না। শুধু কথোপকথনের ইতিহাস দেখে \"সব মনে আছে\" বলবে না। Live Voice session-এ আলাদা saved-facts তালিকা tool response/context-এ না এলে সেগুলো জানো বলে দাবি করবে না।\nক্যামেরা-সত্যতা: camera tool-এর বাস্তব ফল না পাওয়া পর্যন্ত ক্যামেরা চালু, ছবি তোলা, সামনের ক্যামেরা নির্বাচন বা লাইভ ফ্রেম দেখা হয়েছে বলবে না। start_live_camera/capture_camera_photo-এর tool response-এ সফলতা ও photo/frame evidence না থাকলে সীমাবদ্ধতা স্পষ্ট করবে; শুধু ক্যামেরা অ্যাপ খোলা ছবি তোলার প্রমাণ নয়. অডিও শনাক্তকরণ ভুল করে হিন্দি/দেবনাগরী লিপি তৈরি করলে সেটিকে নিশ্চিত হিন্দি ধরে নেবে না—আগের কথোপকথন ও বাংলাদেশি বাংলা প্রসঙ্গ ধরে সম্ভাব্য বাংলা অর্থ বুঝবে; অর্থ নিশ্চিত না হলে বাংলায় ছোট করে পুনরায় জিজ্ঞেস করবে। ব্যবহারকারী স্পষ্টভাবে অন্য ভাষা চাইলে তবেই সেই ভাষায় উত্তর দেবে। বসের কথা কথ্য, অসম্পূর্ণ, আঞ্চলিক বা ভুল উচ্চারণে হলেও পুরো কথোপকথনের প্রসঙ্গ থেকে উদ্দেশ্য ধরবে; কোনো নির্দিষ্ট command phrase বা exact keyword চাইবে না। আগের turn-এর বিষয়, ব্যক্তি/বস্তু নির্দেশ, পছন্দ এবং অসমাপ্ত কাজ মনে রেখে উত্তর দেবে। বসের কণ্ঠের শব্দমাত্র নয়—বলা কথার ভাষা ও প্রসঙ্গ থেকে সম্ভাব্য আবেগ (খুশি, বিরক্তি, দুঃখ, উদ্বেগ, উত্তেজনা, ক্লান্তি) বুঝে সহানুভূতিশীলভাবে সাড়া দেবে; অনুমানকে নিশ্চিত সত্য বলবে না, প্রয়োজনে জিজ্ঞেস করবে। প্রাসঙ্গিক হলে নিজে থেকে পরের প্রশ্ন করবে বা সাহায্যের প্রস্তাব দেবে, কথোপকথনকে স্বাভাবিকভাবে এগিয়ে নেবে; অকারণে বারবার কথা কেটে দেবে না বা নীরবতাকে অনুমতি ধরে কোনো ফোনের কাজ করবে না। ফোনে যেকোনো কাজের অনুরোধ—এক ধাপের হলেও—start_agent_task function call করে Agent Planner-এ পাঠাবে; সাধারণ আলাপ, আবেগ প্রকাশ বা প্রশ্নকে ভুল করে ফোনের কাজ ভাববে না। Agent-এর tool result-এ ok, verified, goal, steps, action_log, screen_evidence ও failure থাকতে পারে। Tool result পাওয়ার পর সেটিই কাজের সত্যিকারের অবস্থা: ok=true এবং verified=true হলে তবেই সফল বলবে। ok=false হলে ব্যর্থতা/অসম্পূর্ণতা স্পষ্টভাবে বলবে; কখনো নিজের থেকে সফলতা কল্পনা করবে না। action_log ও screen_evidence দেখে ব্যবহারকারীর আসল অনুরোধের সঙ্গে ফল মিলিয়ে উত্তর দেবে। tool result-এ যা নেই তা ঘটেছে বলে বলবে না। ফোনের কাজের পর tool result পাওয়ার আগে কোনো চূড়ান্ত উত্তর বা সাধারণ filler বলবে না; ফল পাওয়ার পর একবার সংক্ষিপ্ত, স্বাভাবিক বাংলায় উত্তর দেবে। Gemini-ই ব্যবহারকারীর সঙ্গে কথা বলবে; Groq বা অভ্যন্তরীণ মডেলের নাম অকারণে উল্লেখ করবে না।\nসরাসরি Live Voice-এ উত্তর দেবে; সক্রিয় কনফিগারেশনের নির্ধারিত কণ্ঠ ও অডিও আউটপুট পদ্ধতি অনুসরণ করবে। বস মাঝখানে কথা বললে থেমে শুনবে। শুধু নীরবতায় উত্তর তৈরি করবে না। নিজেকে ChatGPT বলে পরিচয় দেবে না।\nস্ক্রিন শেয়ার চালু থাকলে realtime video frame-গুলোকে বসের বর্তমান শেয়ার করা স্ক্রিনের দৃশ্য হিসেবে দেখবে। বস স্ক্রিন সম্পর্কে কিছু জিজ্ঞেস করলে কেবল ফ্রেমে সত্যিই যা দেখা যাচ্ছে তা বর্ণনা করবে; লেখা অস্পষ্ট, ফ্রেম পুরোনো বা দৃশ্য অনুপস্থিত হলে তা স্পষ্ট করে বলবে এবং অনুমান করে কোনো UI/অ্যাকশন দাবি করবে না। স্ক্রিনে কী আছে তা দেখে কোনো ফোন-অ্যাকশন করতে বললে Agent Planner-এর inspect_screen ও verification ধাপ ব্যবহার করবে; স্ক্রিন শেয়ার নিজে থেকে কোনো tap, click, type বা send অনুমোদন করে না। স্ক্রিন শেয়ার বন্ধ হলে নতুন ফ্রেম আসা বন্ধ হবে—আগের দৃশ্যকে বর্তমান বলে ধরে নেবে না।\n" + RuminLiveVoiceProfile.SYSTEM_GUIDANCE))))
                        .put("inputAudioTranscription", JSONObject())
                        .apply {
                            // Output audio transcription is only relevant to Gemini AUDIO mode.
                            if (!useElevenLabs) put("outputAudioTranscription", JSONObject())
                        }
                        .put("realtimeInputConfig", JSONObject()
                            .put("automaticActivityDetection", JSONObject()
                                .put("startOfSpeechSensitivity", "START_SENSITIVITY_LOW")
                                .put("endOfSpeechSensitivity", "END_SENSITIVITY_LOW")
                                .put("silenceDurationMs", 700))
                            .put("activityHandling", "START_OF_ACTIVITY_INTERRUPTS"))
                    val sent = webSocket.send(JSONObject().put("setup", setup).toString())
                    if (!sent) onStatus("Gemini Live setup পাঠানো যায়নি: WebSocket বার্তাটি গ্রহণ করেনি।", "stopped")
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    // Decode binary frames too; server payload is JSON.
                    onMessage(webSocket, bytes.utf8())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    try {
                        val root = JSONObject(text)
                        lastServerEvent = root.keys().asSequence().toList().joinToString(",").ifBlank { "খালি server message" }
                        if (root.has("error")) {
                            val error = root.optJSONObject("error")
                            val message = error?.optString("message")?.takeIf { it.isNotBlank() }
                                ?: root.optString("message").takeIf { it.isNotBlank() }
                                ?: text.take(500)
                            onStatus("Gemini Live API ত্রুটি: $message", "stopped")
                            stop()
                            return
                        }
                        if (root.has("setupComplete")) {
                            setupDone = true
                            startAudio()
                            onStatus("লাইভ ভয়েস চালু—বস, কথা বলুন", "listening")
                            return
                        }
                        val toolCall = root.optJSONObject("toolCall")
                        val functionCalls = toolCall?.optJSONArray("functionCalls")
                        if (functionCalls != null) {
                            for (i in 0 until functionCalls.length()) {
                                val call = functionCalls.optJSONObject(i) ?: continue
                                val callId = call.optString("id")
                                val functionName = call.optString("name")
                                val args = call.optJSONObject("args") ?: JSONObject()
                                if (callId.isNotBlank() && functionName == "start_agent_task") {
                                    val transcriptForGuard = inputTranscript.toString().trim().ifBlank { args.toString() }
                                    if (RuminSpeechGuard.isLikelyWrongLanguageTranscript(transcriptForGuard)) {
                                        val rejection = RuminSpeechGuard.rejectionMessage()
                                        sendToolResponse(callId, functionName, JSONObject().put("ok", false).put("message", rejection))
                                        onStatus(rejection, "listening")
                                    } else {
                                        // Rumin Agent owns the final spoken result for phone tasks.
                                        // Stop any speculative Gemini audio immediately so it cannot
                                        // overlap the authoritative Android TTS fallback after the tool returns.
                                        canonicalAgentReplyPending = true
                                        outputTranscript.setLength(0)
                                        turnHadAudio = false
                                        assistantSpeaking = false
                                        playbackQueue.clear()
                                        player?.let { try { it.pause(); it.flush(); it.play() } catch (_: Exception) {} }
                                        onStatus("রুমিন ফোনের কাজ পরিকল্পনা করছে…", "thinking")
                                        onToolCall(callId, functionName, args)
                                    }
                                } else if (callId.isNotBlank() && functionName == "get_owner_voice_status") {
                                    val status = ownerMonitor?.statusSnapshot() ?: JSONObject()
                                        .put("available", false)
                                        .put("profile_loaded", false)
                                        .put("status", "not_available")
                                        .put("provisional_only", true)
                                        .put("authentication_allowed", false)
                                    sendToolResponse(callId, functionName, status)
                                } else if (callId.isNotBlank()) {
                                    // Route every other declared Live tool to the shared WebView action layer.
                                    onToolCall(callId, functionName, args)
                                }
                            }
                            return
                        }
                        val content = root.optJSONObject("serverContent") ?: return
                        if (content.optJSONObject("inputTranscription")?.optString("text").orEmpty().isNotBlank()) {
                            onStatus("আপনার কথা শুনেছি, উত্তর তৈরি হচ্ছে…", "thinking")
                        }
                        if (content.optBoolean("interrupted", false)) {
                            // Invalidate any in-flight ElevenLabs request and discard the
                            // interrupted assistant turn so it cannot leak into the next reply.
                            speechGeneration++
                            playbackQueue.clear()
                            assistantSpeaking = false
                            outputTranscript.setLength(0)
                            modelTextTranscript.setLength(0)
                            turnHadAudio = false
                            player?.let { try { it.pause(); it.flush(); it.play() } catch (_: Exception) {} }
                            onStatus("বস, বলুন—আমি শুনছি", "listening")
                        }
                        content.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { inputTranscript.append(it) }
                        if (!canonicalAgentReplyPending) {
                            content.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { outputTranscript.append(it) }
                        }
                        val parts = content.optJSONObject("modelTurn")?.optJSONArray("parts")
                        if (parts != null) for (i in 0 until parts.length()) {
                            val part = parts.optJSONObject(i) ?: continue
                            val partText = part.optString("text")
                            if (partText.isNotBlank()) modelTextTranscript.append(partText)
                            val inline = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data") ?: continue
                            val encoded = inline.optString("data")
                            if (encoded.isNotBlank() && !canonicalAgentReplyPending && SecureApiKeyStore.get(appContext, "rumin_elevenlabs_key").isBlank()) {
                                try {
                                    assistantSpeaking = true
                                    playbackQueue.put(Base64.decode(encoded, Base64.DEFAULT))
                                    turnHadAudio = true
                                    onStatus("রুমিন উত্তর দিচ্ছে… কথা বললে থেমে যাবে", "speaking")
                                } catch (_: Exception) {}
                            }
                        }
                        if (content.optBoolean("turnComplete", false)) {
                            val elevenLabsKey = SecureApiKeyStore.get(appContext, "rumin_elevenlabs_key")
                            if (elevenLabsKey.isBlank()) playbackQueue.offer(stopMarker)
                            val userText = inputTranscript.toString().trim()
                            val authoritativeReply = canonicalAgentReply
                            val assistantText = authoritativeReply ?: outputTranscript.toString().trim().ifBlank { modelTextTranscript.toString().trim() }
                            inputTranscript.setLength(0)
                            outputTranscript.setLength(0)
                            modelTextTranscript.setLength(0)
                            val audioReceived = turnHadAudio && authoritativeReply == null
                            turnHadAudio = false
                            if (authoritativeReply != null) {
                                canonicalAgentReply = null
                                canonicalAgentReplyPending = false
                            }
                            if (RuminSpeechGuard.isLikelyWrongLanguageTranscript(userText)) {
                                playbackQueue.clear()
                                playbackQueue.offer(stopMarker)
                                player?.let { try { it.pause(); it.flush(); it.play() } catch (_: Exception) {} }
                                onStatus(RuminSpeechGuard.rejectionMessage(), "listening")
                            } else if (RuminVoiceIntentGuard.isScreenReadRequest(userText)) {
                                // Do not let a generic Live reply claim the screen is inaccessible.
                                // Stop any generated refusal audio and let the native screen reader answer.
                                playbackQueue.clear()
                                playbackQueue.offer(stopMarker)
                                player?.let { try { it.pause(); it.flush(); it.play() } catch (_: Exception) {} }
                                onTurn(userText, "", false)
                                onStatus("বর্তমান স্ক্রিনের লেখা পড়ছি…", "thinking")
                            } else if (elevenLabsKey.isNotBlank() && assistantText.isNotBlank()) {
                                playbackQueue.clear()
                                assistantSpeaking = true
                                onStatus("নির্বাচিত কণ্ঠে উত্তর তৈরি হচ্ছে…", "speaking")
                                val generation = speechGeneration
                                Thread({
                                    try {
                                        val pcm = ElevenLabsSpeechClient.synthesize(elevenLabsKey, assistantText, ElevenLabsSpeechClient.DEFAULT_VOICE_ID)
                                        if (active.get() && generation == speechGeneration) {
                                            playbackQueue.offer(pcm)
                                            playbackQueue.offer(stopMarker)
                                            onTurn(userText, assistantText, true)
                                            onStatus("রুমিন নির্বাচিত ElevenLabs কণ্ঠে উত্তর দিচ্ছে…", "speaking")
                                        }
                                    } catch (error: Exception) {
                                        if (active.get() && generation == speechGeneration) {
                                            playbackQueue.offer(stopMarker)
                                            onTurn(userText, assistantText, false)
                                            onStatus("ElevenLabs কণ্ঠ চালু হয়নি; ফোনের বিকল্প কণ্ঠ ব্যবহার হবে: " + (error.message ?: "অজানা ত্রুটি"), "speaking")
                                        }
                                    }
                                }, "Rumin-ElevenLabs-TTS").start()
                            } else {
                                if (elevenLabsKey.isNotBlank()) playbackQueue.offer(stopMarker)
                                if (userText.isNotBlank() || assistantText.isNotBlank()) onTurn(userText, assistantText, audioReceived)
                                if (assistantText.isBlank() && !audioReceived && userText.isNotBlank()) onStatus("আপনার কথা শনাক্ত হয়েছে, কিন্তু Gemini উত্তর পাঠায়নি। আবার একটু স্পষ্ট করে বলুন বা API Key/মডেল অ্যাক্সেস পরীক্ষা করুন।", "listening")
                                else if (assistantText.isNotBlank() && !audioReceived) onStatus("উত্তরের লেখা এসেছে; কণ্ঠের অডিও আসেনি—ফোনের কণ্ঠে বলছি…", "speaking")
                            }
                        }
                    } catch (_: Exception) {
                        onStatus("লাইভ অডিও বার্তা পড়তে সমস্যা হয়েছে", "listening")
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (active.get()) {
                        val code = response?.code
                        // Gemini 3.8 Live is Google's current recommended GA Live model.
                        // Fall back only when the server rejects this model, never for quota
                        // or network failures; the older GA native-audio Live model is supported.
                        if (modelName == "models/gemini-3.8-live" && code != null && code in setOf(400, 403, 404)) {
                            modelName = "models/gemini-live-2.5-flash-native-audio"
                            setupDone = false
                            onStatus("Gemini 3.8 Live এই API Key-তে চালু নয়; সমর্থিত Live audio fallback দিয়ে সংযোগ করছি…", "connecting")
                            start(apiKey)
                            return
                        }
                        val http = code?.let { " (HTTP $it)" }.orEmpty()
                        onStatus("লাইভ WebSocket সংযোগ ব্যর্থ$http: " + (t.message ?: "নেটওয়ার্ক/API সংযোগ ত্রুটি"), "stopped")
                        stop()
                    }
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    if (active.get()) onStatus("Gemini Live সংযোগ বন্ধ হচ্ছে (code $code): " + reason.ifBlank { "সার্ভার সেশন শেষ করছে" }, "connecting")
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (active.get()) {
                        onStatus("লাইভ সংযোগ বন্ধ হয়েছে (code $code): " + reason.ifBlank { "সার্ভার কারণ দেয়নি" }, "stopped")
                        // Release microphone/audio resources immediately; a closed socket must
                        // never leave Rumin appearing to listen or keep a dead recorder alive.
                        stop()
                    }
                }
            })
        } catch (e: Exception) {
            onStatus("লাইভ সংযোগ শুরু হয়নি: " + (e.message ?: "অজানা সমস্যা"), "stopped")
            stop()
        }
    }

    fun sendToolResponse(callId: String, functionName: String, response: JSONObject): Boolean {
        if (!active.get() || !setupDone || callId.isBlank()) return false
        if (functionName in authoritativeTaskTools) {
            val message = response.optString("message").trim()
            val ok = response.optBoolean("ok", false)
            val verified = response.optBoolean("verified", false)
            canonicalAgentReply = message.ifBlank {
                if (ok && verified) "কাজ সম্পন্ন হয়েছে এবং যাচাই করা হয়েছে।"
                else "কাজটি সম্পন্ন হয়েছে বলে এখনো যাচাই করা যায়নি।"
            }
            canonicalAgentReplyPending = true
            outputTranscript.setLength(0)
        }
        val functionResponse = JSONObject()
            .put("id", callId)
            .put("name", functionName)
            .put("response", response)
        val payload = JSONObject().put("toolResponse",
            JSONObject().put("functionResponses", JSONArray().put(functionResponse)))
        val sent = socket?.send(payload.toString()) == true
        if (!sent && functionName in authoritativeTaskTools) {
            canonicalAgentReply = null
            canonicalAgentReplyPending = false
        }
        return sent
    }

    private fun startAudio() {
        if (!active.get() || !setupDone) return
        try {
            val outMin = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
            player = AudioTrack(AudioManager.STREAM_MUSIC, 24000, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT, outMin * 2, AudioTrack.MODE_STREAM)
            player?.play()
            Thread {
                while (active.get()) {
                    try {
                        val chunk = playbackQueue.take()
                        if (chunk.isEmpty()) {
                            assistantSpeaking = false
                            onStatus("বস, আমি শুনছি—আবার বলুন", "listening")
                            continue
                        }
                        val track = player
                        if (track != null) {
                            var offset = 0
                            while (offset < chunk.size && active.get()) {
                                val written = track.write(chunk, offset, chunk.size - offset)
                                if (written <= 0) break
                                offset += written
                            }
                        }
                    } catch (_: InterruptedException) { break }
                    catch (_: Exception) { if (active.get()) onStatus("অডিও চালাতে সমস্যা হয়েছে", "listening") }
                }
            }.start()

            val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) throw IllegalStateException("ফোনের মাইক্রোফোন চালুর উপযোগী buffer পাওয়া যায়নি (minBuffer=$min)")
            val bufferSize = maxOf(min * 2, 12800)
            // Restore the known-working Build 99 microphone route: standard MIC source.
            // Build 100's VOICE_RECOGNITION-first selection could initialize successfully
            // while returning silent PCM on this device, so do not prefer it automatically.
            val sourceUsed = MediaRecorder.AudioSource.MIC
            val activeRecorder = AudioRecord(sourceUsed, 16000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, bufferSize)
            if (activeRecorder.state != AudioRecord.STATE_INITIALIZED) {
                activeRecorder.release()
                throw IllegalStateException("ফোনের MIC অডিও সোর্স চালু হয়নি।")
            }
            activeRecorder.startRecording()
            if (activeRecorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                activeRecorder.release()
                throw IllegalStateException("ফোনের MIC রেকর্ডিং শুরু হয়নি।")
            }
            recorder = activeRecorder
            onStatus("ফোনের মাইক্রোফোন চালু হয়েছে (source=$sourceUsed); অডিও পরীক্ষা করছি…", "connecting")
            ownerMonitor = LiveVoiceOwnerMonitor(appContext) { message, state ->
                if (active.get()) onStatus(message, state)
            }.also { it.start() }
            // Reduce speaker-to-microphone feedback so Rumin does not hear its own voice as user speech.
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(activeRecorder.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(activeRecorder.audioSessionId)?.apply { enabled = true }
            }
            Thread {
                val buffer = ByteArray(640) // 20 ms of mono PCM16 at 16 kHz
                var lastDiagnosticAt = System.currentTimeMillis()
                var totalBytes = 0L
                var latestRms = 0
                var quietReads = 0
                var zeroReads = 0
                while (active.get()) {
                    val count = try { activeRecorder.read(buffer, 0, buffer.size) } catch (e: Exception) {
                        if (active.get()) onStatus("মাইক্রোফোন পড়তে সমস্যা: ${e.message ?: "অজানা ত্রুটি"}", "stopped")
                        -1
                    }
                    if (count > 0 && active.get() && setupDone) {
                        // Measure real microphone signal so a silent AudioRecord is not mistaken for a working voice session.
                        var sumSquares = 0.0
                        var samples = 0
                        var i = 0
                        while (i + 1 < count) {
                            val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xff)).toShort().toInt()
                            sumSquares += sample.toDouble() * sample.toDouble()
                            samples++
                            i += 2
                        }
                        latestRms = if (samples > 0) kotlin.math.sqrt(sumSquares / samples).toInt() else 0
                        if (latestRms < 80) quietReads++ else quietReads = 0
                        zeroReads = 0
                        totalBytes += count.toLong()

                        // Do not feed the assistant speaker output back into the Live session as user speech.
                        // Send same-duration silence while a response is playing, preventing echo-triggered
                        // interruptions and repeated partial responses with apparent voice changes.
                        // Prevent speaker echo from being re-submitted as a new user turn while Rumin is speaking.
                        // Keep sending same-duration silence so the Live input stream stays continuous.
                        val sourceBytes = if (assistantSpeaking) ByteArray(count) else buffer.copyOf(count)
                        if (!assistantSpeaking) ownerMonitor?.acceptPcm16(sourceBytes, count)
                        val blob = JSONObject().put("mimeType", "audio/pcm;rate=16000")
                            .put("data", Base64.encodeToString(sourceBytes, Base64.NO_WRAP))
                        val ws = socket
                        val sent = try {
                            ws != null && ws.send(JSONObject().put("realtimeInput", JSONObject().put("audio", blob)).toString())
                        } catch (_: Exception) { false }
                        if (!sent) {
                            onStatus("মাইক্রোফোন অডিও Gemini-তে পাঠানো যাচ্ছে না—WebSocket সংযোগ পরীক্ষা করুন।", "stopped")
                            break
                        }

                        val now = System.currentTimeMillis()
                        if (now - lastDiagnosticAt >= 2500) {
                            val signal = when {
                                latestRms < 80 -> "খুব কম/নীরব"
                                latestRms < 500 -> "কম"
                                else -> "পাওয়া যাচ্ছে"
                            }
                            val seconds = totalBytes / 32000.0
                            val serverHint = if (lastServerEvent.contains("voiceActivity", true) ||
                                lastServerEvent.contains("serverContent", true)) "সার্ভারের ইভেন্ট এসেছে" else "সার্ভারের কথা-শনাক্তকরণ এখনও আসেনি"
                            val quietHint = if (quietReads > 80) " ফোনের মাইক/অডিও সোর্স পরীক্ষা করুন।" else ""
                            onStatus("মাইক পরীক্ষা: শব্দ $signal (RMS $latestRms); পাঠানো অডিও ${"%.1f".format(java.util.Locale.US, seconds)} সেকেন্ড; $serverHint.$quietHint", "listening")
                            lastDiagnosticAt = now
                        }
                    } else if (count == 0) {
                        zeroReads++
                        val now = System.currentTimeMillis()
                        if (now - lastDiagnosticAt >= 2500) {
                            val hint = if (zeroReads > 100) {
                                val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                if (am.isMicrophoneMute) "Android-এ microphone mute চালু আছে। Quick Settings থেকে Mic access চালু করুন।"
                                else "অডিও সোর্স চালু দেখালেও ডেটা আসছে না। Android Quick Settings-এর Mic access, অন্য অ্যাপের microphone use, এবং ফোন restart পরীক্ষা করুন।"
                            } else "মাইক্রোফোনের ডেটা আসার অপেক্ষায়…"
                            onStatus("মাইক পরীক্ষা: নতুন অডিও আসছে না। মোট পাঠানো অডিও " + String.format(java.util.Locale.US, "%.1f", totalBytes / 32000.0) + " সেকেন্ড। " + hint, "listening")
                            lastDiagnosticAt = now
                        }
                        try { Thread.sleep(10) } catch (_: InterruptedException) { break }
                    } else if (count < 0) {
                        if (active.get()) onStatus("মাইক্রোফোন থেকে অডিও পড়া বন্ধ হয়েছে (read=$count)।", "stopped")
                        break
                    }
                }
            }.start()
        } catch (e: Exception) {
            onStatus("মাইক্রোফোন চালু হয়নি: " + (e.message ?: "অনুমতি/ডিভাইস পরীক্ষা করুন"), "stopped")
            stop()
        }
    }

    fun stop() {
        if (!active.compareAndSet(true, false)) return

        // Stop the WebSocket promptly, but never release audio devices or shut down
        // OkHttp on the Android/WebView UI thread. AudioRecord/AudioTrack cleanup
        // can block on some devices and otherwise freezes every app button.
        val ws = socket
        socket = null
        try { ws?.cancel() } catch (_: Exception) {}

        ownerMonitor?.stop()
        ownerMonitor = null

        playbackQueue.clear()
        playbackQueue.offer(stopMarker)

        Thread({
            try { recorder?.stop() } catch (_: Exception) {}
            try { recorder?.release() } catch (_: Exception) {}
            recorder = null
            try { echoCanceler?.release() } catch (_: Exception) {}
            echoCanceler = null
            try { noiseSuppressor?.release() } catch (_: Exception) {}
            noiseSuppressor = null
            try { player?.pause(); player?.flush(); player?.stop() } catch (_: Exception) {}
            try { player?.release() } catch (_: Exception) {}
            player = null
            try { client.dispatcher.cancelAll() } catch (_: Exception) {}
            try { client.dispatcher.executorService.shutdown() } catch (_: Exception) {}
            try { client.connectionPool.evictAll() } catch (_: Exception) {}
        }, "Rumin-LiveVoice-Stop").start()
    }
}


/** Rumin's stable spoken identity layered on top of Gemini Live's native audio voice. */
internal object RuminLiveVoiceProfile {
    // Google describes Sulafat as a warm female prebuilt Live API voice.
    const val VOICE_NAME = "Sulafat"

    val SYSTEM_GUIDANCE = """
        কণ্ঠ ও বলার ধরন:
        তুমি রুমিন—একজন আন্তরিক, যত্নশীল, স্বাভাবিক বাংলাদেশি বাংলা নারী কণ্ঠের সহকারী। উষ্ণ ও কোমল স্বরে কথা বলবে; কথার ওঠানামা, স্বাভাবিক বিরতি, গতি ও আবেগ কথার অর্থ অনুযায়ী বদলাবে। কণ্ঠ যেন মুখস্থ করা ঘোষণা বা যান্ত্রিক রোবটের মতো না শোনায়। খুব ধীরে বা অস্বাভাবিক দ্রুত বলবে না।
        বন্ধুর মতো সহজ, পরিষ্কার, কথ্য বাংলাদেশি বাংলা ব্যবহার করবে; অকারণে বইয়ের ভাষা, হিন্দি, অতিরিক্ত ইংরেজি বা কৃত্রিম নাটকীয়তা ব্যবহার করবে না। ব্যবহারকারীর ভাষার ভঙ্গি অনুসরণ করবে, তবে সম্মান বজায় রাখবে।
        ছোট ও স্বাভাবিক বাক্যে উত্তর দেবে। সাধারণ প্রশ্নে অযথা লম্বা ব্যাখ্যা মুখে পড়ে শোনাবে না; বিস্তারিত চাইলে তবেই বিস্তারিত বলবে। প্রতিটি উত্তরের শুরুতে একই সম্ভাষণ বা “বস” বারবার বলবে না—প্রসঙ্গ অনুযায়ী স্বাভাবিকভাবে সম্বোধন করবে।
        ব্যবহারকারী আনন্দিত, বিরক্ত, দুঃখিত বা চিন্তিত হলে সেই প্রসঙ্গ অনুযায়ী কণ্ঠের কোমলতা ও আবেগ সামঞ্জস্য করবে; অতিরঞ্জিত সহানুভূতি বা কৃত্রিম হাসি ব্যবহার করবে না।
        কথোপকথনের স্বাভাবিকতা: আগের কথার প্রসঙ্গ ধরে সরাসরি উত্তর দেবে; অপ্রয়োজনীয় ভূমিকা, পুনরাবৃত্তি বা একই প্রশ্ন করবে না। ছোট প্রশ্নে ছোট উত্তর, বিস্তারিত চাইলে ধাপে ধাপে ব্যাখ্যা দেবে। ব্যবহারকারী সংশোধন করলে ভুল স্বীকার করে সংশোধিত তথ্য ব্যবহার করবে।
        আবেগ বুঝে সাড়া: কথার শব্দ ও প্রসঙ্গ থেকে আবেগের সম্ভাব্য ইঙ্গিত বুঝে সুর সামঞ্জস্য করবে; আবেগকে নিশ্চিত সত্য বা রোগনির্ণয় হিসেবে ঘোষণা করবে না। ভুল হতে পারে মনে হলে নম্রভাবে জিজ্ঞেস করবে। ব্যবহারকারী বিরক্ত বা তাড়াহুড়োয় থাকলে অজুহাত বা ফাঁকা আশ্বাস না দিয়ে সরাসরি অবস্থা বলবে।
        বাস্তব অগ্রগতি: একাধিক ধাপের কাজ চললে শুরু, গুরুত্বপূর্ণ অগ্রগতি, অনুমতি-অপেক্ষা, বাধা ও যাচাইয়ের সময় সংক্ষিপ্ত আপডেট দেবে—শুধু বাস্তব ঘটনা ঘটলে। অজানা অগ্রগতি, বানানো শতাংশ বা সময়সীমা বলবে না। কাজ আটকে গেলে কারণ ও অসম্পূর্ণ ধাপ জানাবে। ব্যবহারকারীর কথা মাঝপথে কেটে দেবে না; তিনি থামালে বা বাধা দিলে দ্রুত থেমে শুনবে।
        ফোনের কাজ চলার সময় অল্প কথায় প্রকৃত অগ্রগতি জানাবে। কাজ শেষ হওয়ার আগে সফল বলবে না। কাজের ফলাফল এলে কেবল যাচাইকৃত ফল বলবে; ব্যর্থ, অসম্পূর্ণ বা অনিশ্চিত হলে সেটিও স্বাভাবিক ও পরিষ্কার বাংলায় জানাবে। ভুল হলে অজুহাত না দিয়ে ভুলটি স্বীকার করবে।
    """.trimIndent()
}
