const fs = require('fs');
const assert = require('assert');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const store = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminTaskMemoryStore.kt', 'utf8');

assert(html.includes('id="todayTasksPanel"'), 'Today Tasks panel must exist');
assert(html.includes('id="todayTasksList"'), 'Today Tasks list container must exist');
assert(html.includes("function refreshTodayTasks()"), 'Today Tasks refresh function must exist');
assert(html.includes("const pending=all.filter(t=>t&&String(t.status||'')!=='completed'&&String(t.status||'')!=='cancelled')"), 'Task panel must list all unfinished tasks regardless of creation date');
assert(html.includes("N.listPersistentTasks(false)"), 'Today Tasks must read persistent native task records');
assert(html.includes("on('refreshTodayTasks',refreshTodayTasks)"), 'Today Tasks refresh control must be wired');
assert(html.includes('refreshTodayTasks();'), 'Today Tasks must load on app startup');
assert(html.includes("function cancelPersistentTask(taskId)"), 'Each unfinished task must have a cancellation action');
assert(html.includes("N.updatePersistentTask(id,'cancelled'"), 'Individual task cancellation must persist cancelled status');
assert(html.includes("on('cancelAllTodayTasks'"), 'The task panel must expose a cancel-all control');
assert(!html.includes('window.__ruminStartupPendingAnnounced'), 'Persistent unfinished tasks must not be announced automatically on app entry');
assert(!html.includes('N.speakText(notice)'), 'Persistent task backlog must not be spoken automatically');
assert(activity.includes('fun listPersistentTasks(unfinishedOnly: Boolean)'), 'Native bridge must expose persistent tasks');
assert(store.includes('"createdAt"') && store.includes('"status"') && store.includes('"description"'), 'Task store must persist date, status and description fields');

assert(!html.includes('todayHeadlinesPanel'), 'Standalone Today Headlines panel must be removed');
assert(!html.includes('todayHeadlinesList'), 'Standalone Today Headlines list must be removed');
assert(!html.includes('refreshTodayHeadlines'), 'Standalone Today Headlines refresh handler must be removed');
assert(html.includes('id="visualRuntimeDom"') && html.includes('id="ruminCameraPreview"') && !html.includes('id="cameraPanel"'), 'Live Camera runtime must remain available to Rumin Agent without a Home-screen panel');
assert(html.includes('navigator.mediaDevices.getUserMedia'), 'Live Camera must use in-app camera stream, not external camera intent');
assert(html.includes("on('startRuminCamera',startRuminCamera)"), 'Live Camera start control must be wired');
assert(html.includes("on('captureRuminCamera',captureRuminCamera)"), 'Live Camera capture control must be wired');
assert(activity.includes('PermissionRequest.RESOURCE_VIDEO_CAPTURE'), 'WebView must handle camera permission requests');
assert(activity.includes('cameraPermission.launch(Manifest.permission.CAMERA)'), 'Camera permission must be requested at runtime');
assert(fs.readFileSync('app/src/main/AndroidManifest.xml','utf8').includes('android.permission.CAMERA'), 'Camera permission must be declared');

assert(html.includes('function renderStoredChatHistory()'), 'Chat view must render persisted conversation history');
assert(html.includes("N.loadChatHistory(100)"), 'Chat view must reload history from native SQLite store');
assert(html.includes("opt(b,'কথোপকথনের ইতিহাস দেখুন'"), 'History must be accessible from the app menu');
assert(activity.includes('fun clearChatHistory(): Boolean'), 'Native bridge must expose chat history clearing');
assert(fs.readFileSync('app/src/main/java/com/ruminai/app/RuminChatHistoryStore.kt','utf8').includes('fun clear(context: Context)'), 'Chat history store must clear persisted SQLite rows');


const imageAnalyzer = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiImageAnalyzer.kt', 'utf8');
assert(activity.includes('fun analyzeImageDataUrl(dataUrl: String'), 'Native bridge must accept an explicitly selected camera still for Gemini analysis');
assert(activity.includes('fun analyzeScreenshot(contentUri: String'), 'Native bridge must accept a saved screenshot for Gemini analysis');
assert(activity.includes('SecureApiKeyStore.get(this@MainActivity, "rumin_gemini_key")'), 'Image analysis must use the encrypted Gemini API key');
assert(activity.includes('GeminiImageAnalyzer.analyze(key, bytes, mime, prompt)'), 'Native bridge must call the Gemini image analyzer');
assert(imageAnalyzer.includes('gemini-2.5-flash:generateContent'), 'Image analyzer must call Gemini multimodal generateContent');
assert(imageAnalyzer.includes('"inline_data"') && imageAnalyzer.includes('"mime_type"'), 'Image analyzer must send image bytes as Gemini inline data');
assert(html.includes("on('analyzeRuminCamera',analyzeRuminCamera)"), 'Camera Gemini analysis button must be wired');
assert(html.includes('N.analyzeImageDataUrl(still.src'), 'Camera still must be sent to Gemini only after explicit button tap');
assert(html.includes('confirm(\'স্ক্রিনশটটি Gemini-তে পাঠিয়ে বিশ্লেষণ করবেন?\')'), 'Screenshot upload to Gemini must require explicit confirmation');
assert(html.includes('N.analyzeScreenshot(window.__lastRuminScreenshotUri'), 'Confirmed screenshot must be sent to Gemini');
assert(html.includes('window.onGeminiImageAnalysis='), 'Gemini image analysis result callback must be handled');


const screenShareService = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminScreenShareService.kt', 'utf8');
const liveVoice = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt', 'utf8');
const manifest = fs.readFileSync('app/src/main/AndroidManifest.xml', 'utf8');
assert(activity.includes('createScreenCaptureIntent()'), 'Screen Share must request Android MediaProjection consent');
assert(activity.includes('fun startScreenShare(): Boolean') && activity.includes('fun stopScreenShare(): Boolean'), 'Native bridge must expose explicit screen share start/stop');
assert(manifest.includes('FOREGROUND_SERVICE_MEDIA_PROJECTION'), 'MediaProjection foreground-service permission must be declared');
assert(manifest.includes('.RuminScreenShareService') && manifest.includes('foregroundServiceType="mediaProjection"'), 'Screen capture must run in a declared mediaProjection foreground service');
assert(screenShareService.includes('createVirtualDisplay(') && screenShareService.includes('ImageReader.newInstance'), 'Screen Share service must capture actual display frames');
assert(screenShareService.includes('RuminLiveVoiceService.current?.sendScreenFrame(jpeg)'), 'Captured screen frames must be forwarded to Gemini Live');
assert(screenShareService.includes('projection?.stop()') && screenShareService.includes('virtualDisplay?.release()'), 'Screen Share must release projection and virtual display on stop');
assert(liveVoice.includes('put("realtimeInput", JSONObject().put("video", video))'), 'Gemini Live must receive screen frames as realtime video input');
assert(!liveVoice.includes('.put("name", "start_screen_share")') && !liveVoice.includes('.put("name", "stop_screen_share")'), 'Gemini Live must not own Screen Share lifecycle function declarations; Rumin Agent owns them');

assert(!html.includes('rumin-screen-share-controls'), 'Floating Screen Share controls must be removed from the UI');
assert(!html.includes('function startRuminScreenShare()') && !html.includes('function stopRuminScreenShare()'), 'Direct Screen Share UI handlers must be removed; Agent owns the tools');
assert(html.includes("'start_screen_share'") && html.includes("'stop_screen_share'"), 'Rumin Agent must retain Screen Share lifecycle tools');
assert(html.includes('প্রধান AI Provider: Gemini 3.8 Flash'), 'Gemini must be the fixed primary Provider');
assert(!html.includes('id="ruminPrimaryProvider"'), 'Manual Provider selector must be removed');
assert(!html.includes("['grok',LS.get('rumin_grok_key')]") && !html.includes("['openai',LS.get('rumin_openai_key')]") && !html.includes("['muse',LS.get('rumin_muse_key')]"), 'Grok, ChatGPT/OpenAI and Muse must be removed from provider routing');
assert((html.match(/const providerEntries=\[/g)||[]).length===2, 'Answer and task-planner lanes must both use the same Gemini-first provider list');
assert((html.match(/\['gemini',LS.get\('rumin_gemini_key'\)\]/g)||[]).length===2, 'Gemini must lead both answer and task-planner lanes');
assert(html.includes("['groq',LS.get('rumin_groqcloud_key')]"), 'Groq may remain only as the configured backup');
assert(html.includes("কমান্ডের আগে বর্তমান স্ক্রিন ও লেখা পড়ছি…"), 'Rumin must inspect the current screen before planning every command');
assert(html.includes("callTool('inspect_screen','smart','',7000)"), 'Every Rumin command must request a fresh native screen/OCR snapshot before the planner runs');
assert(html.includes('pixel-level live video sharing still requires the Android consent prompt'), 'Screen reading must not bypass Android MediaProjection consent');
assert(!html.includes("if(live&&!resume?.awaitingPermission&&!explicitlyStoppingScreenShare)"), 'ordinary Live phone commands must not trigger automatic screen-share startup');
assert(!html.includes("const shareRequest=await callTool('start_screen_share')"), 'ordinary phone command preflight must not start MediaProjection');
assert(html.includes("if(x.tool==='start_screen_share'&&r.permission_prompt_requested&&!r.screen_share_active)"), 'explicit screen-share requests must still resume after Android consent');
assert(html.includes("awaitingPermission:'screen_share'"), 'Agent must preserve a recoverable checkpoint while Android MediaProjection consent is pending');
assert(activity.includes('isScreenShareConsentPending'), 'Native bridge must expose pending Android consent state to the Agent');
assert(html.includes('for(let consentWait=0;consentWait<240;consentWait++)'), 'Agent must wait for the one-time Android consent instead of requiring a second spoken command');
assert(html.includes('Screen Share verified after Android consent; Agent resumed automatically'), 'Agent must automatically resume the original phone task after the first real screen frame is submitted');
assert(html.includes("get_rumin_visual_capabilities"), 'Agent must verify that a real screen frame was submitted before resuming after consent');


assert(!html.includes('gemini-lite') && !html.includes('Flash-Lite') && !html.includes('flash-lite'), 'Gemini Flash-Lite must be removed entirely');
assert((html.match(/\['groq',LS.get\('rumin_groqcloud_key'\)\]/g)||[]).length===2, 'Groq must be the only backup in both answer and task-planner lanes');



console.log('Today Tasks contract: PASS');
