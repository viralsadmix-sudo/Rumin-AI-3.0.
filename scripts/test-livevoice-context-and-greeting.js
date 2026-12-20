const fs = require('fs');
const assert = require('assert');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const live = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt', 'utf8');
const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const service = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminLiveVoiceService.kt', 'utf8');

assert(!html.includes("add('আসসালামু আলাইকুম বস! আমি রুমিন AI।"), 'WebView must not emit an automatic startup greeting');
assert(!html.includes('রুমিন: আসসালামু আলাইকুম বস! আমি প্রস্তুত।'), 'Home transcript must not show a repeated startup greeting');
assert(html.includes("reply('হ্যালো বস, শুনছি।'"), 'Explicit greeting response should be brief and must not ask how to help');
assert(!html.includes('বলুন, কীভাবে সাহায্য করব?'), 'Generic help prompt must not be repeated');
assert(html.includes('“বাবু”') && html.includes('“সোনা”') && html.includes('“জান”'), 'Intent Router should include the requested affectionate Bengali style');
assert(html.includes('কীভাবে সাহায্য করতে পারি') && html.includes('নিজে থেকে greeting'), 'Intent Router should suppress unsolicited greetings');
assert(live.includes('“বাবু”') && live.includes('“সোনা”') && live.includes('“জান”'), 'Live Voice should include the requested affectionate Bengali style');
assert(live.includes('কীভাবে সাহায্য করতে পারি') && live.includes('নিজে থেকে কথা শুরু করবে না'), 'Live Voice must not initiate repetitive greetings');
assert(live.includes('recentConversationContext()'), 'Live Voice system instruction must include archived conversation context');
assert(live.includes('initialConversationHistory'), 'Live Voice must accept archived conversation history');
assert(live.includes('recentConversationContext()') && live.includes('lines.joinToString'), 'Live Voice must build a readable recent-turn context');
assert(html.includes('N.appendChatHistory') && html.includes('N.loadChatHistory'), 'WebView must continue persisting and restoring chat turns');
assert(activity.includes('RuminChatHistoryStore.loadRecent(this@MainActivity, 30)'), 'MainActivity must pass archived turns to Live Voice');
assert(service.includes('EXTRA_CONVERSATION_HISTORY') && service.includes('conversationHistory'), 'Live Voice service must preserve history on session startup');
assert(service.includes('conversationHistory\n        )') || service.includes('conversationHistory\r\n        )'), 'Live Voice service must pass history to GeminiLiveVoice');

console.log('Live Voice context, greeting suppression, and Bengali style checks passed.');
