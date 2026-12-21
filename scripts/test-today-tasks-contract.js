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
assert(html.includes("function resumePersistentTask(taskId)"), 'Blocked or interrupted tasks must expose an explicit resume action');
assert(html.includes("checkpoint&&String(checkpoint.memoryTaskId||'')===id"), 'Resume must reuse only the checkpoint belonging to the selected task');
assert(html.includes("{memoryTaskId:id,step:0,inFlight:false,screen:'',log:[],recipe:[]}"), 'Tasks without a matching checkpoint must restart with a fresh screen inspection');
assert(html.includes("resume.addEventListener('click',()=>resumePersistentTask(t.id))"), 'Each resumable task must call the explicit resume handler');
assert(html.includes("resume.textContent='চালান'"), 'The Today Tasks UI must show a Bengali resume action');
assert(html.includes("if(agentRun||busy){status('অন্য একটি কাজ চলছে; সেটি শেষ হলে আবার চেষ্টা করুন');return false}"), 'Resume must not start over an active Agent run or chat response');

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


const liveVoice = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt', 'utf8');
const manifest = fs.readFileSync('app/src/main/AndroidManifest.xml', 'utf8');
assert(!activity.includes('createScreenCaptureIntent()'), 'Screen Share consent flow must be removed');
assert(!activity.includes('fun startScreenShare(): Boolean') && !activity.includes('fun stopScreenShare(): Boolean'), 'Native Screen Share bridge must be removed');
assert(!manifest.includes('FOREGROUND_SERVICE_MEDIA_PROJECTION'), 'MediaProjection foreground-service permission must be removed');
assert(!manifest.includes('.RuminScreenShareService'), 'Screen Share foreground service must be unregistered');
assert(!html.includes("'start_screen_share'") && !html.includes("'stop_screen_share'"), 'Rumin Agent must not expose Screen Share lifecycle tools');
assert(!html.includes('MediaProjection') && !html.includes('screen_share_active'), 'Screen Share consent and state must be absent from UI and planner');
assert(liveVoice.includes('modelName = "models/gemini-4-live"'), 'Gemini Live Voice must use Gemini 4 Live');
assert(!liveVoice.includes('gemini-live-2.5-flash-native-audio'), 'Retired Gemini 2.5 Live fallback must be removed');

assert(html.includes('AI কাজের পরিকল্পনা: Groq → Gemini Backup'), 'Settings must explain Groq-first task planning with Gemini backup');
assert(!html.includes('id="ruminPrimaryProvider"'), 'Manual Provider selector must be removed');
assert(!html.includes("['grok',LS.get('rumin_grok_key')]") && !html.includes("['openai',LS.get('rumin_openai_key')]") && !html.includes("['muse',LS.get('rumin_muse_key')]"), 'Grok, ChatGPT/OpenAI and Muse must be removed from provider routing');
const answerLane=html.match(/async function askAI\([\s\S]*?const providerEntries=\[([\s\S]*?)\];/);
const plannerLane=html.match(/async function askAgentAI\([\s\S]*?const providerEntries=\[([\s\S]*?)\];/);
assert(answerLane && plannerLane, 'Answer and task-planner provider lanes must both be defined');
assert(answerLane[1].indexOf("['gemini',LS.get('rumin_gemini_key')]") < answerLane[1].indexOf("['groq',LS.get('rumin_groqcloud_key')]"), 'General answer lane must keep Gemini first with Groq backup');
assert(plannerLane[1].indexOf("['groq',LS.get('rumin_groqcloud_key')]") < plannerLane[1].indexOf("['gemini',LS.get('rumin_gemini_key')]"), 'Task Planner must prefer Groq and fail over to Gemini');
assert(html.includes("Task Planner ক্রম: Groq → Gemini Backup"), 'Settings must show the actual Task Planner provider order');
assert(html.includes("কমান্ডের আগে বর্তমান স্ক্রিন ও লেখা পড়ছি…"), 'Rumin must inspect the current screen before planning every command');
assert(html.includes("callTool('inspect_screen','smart','',25000)"), 'Every Rumin command must request a fresh native screen/OCR snapshot before the planner runs');
assert(html.includes("get_rumin_visual_capabilities"), 'Agent must retain camera capability inspection');


assert(!html.includes('gemini-lite') && !html.includes('Flash-Lite') && !html.includes('flash-lite'), 'Gemini Flash-Lite must be removed entirely');
assert((html.match(/\['groq',LS.get\('rumin_groqcloud_key'\)\]/g)||[]).length===2, 'Groq must be the only backup in both answer and task-planner lanes');



console.log('Today Tasks contract: PASS');
