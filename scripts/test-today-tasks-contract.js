const fs = require('fs');
const assert = require('assert');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const store = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminTaskMemoryStore.kt', 'utf8');

assert(html.includes('id="todayTasksPanel"'), 'Today Tasks panel must exist');
assert(html.includes('id="todayTasksList"'), 'Today Tasks list container must exist');
assert(html.includes("function refreshTodayTasks()"), 'Today Tasks refresh function must exist');
assert(html.includes('localDayKey=new Date()') || html.includes('localDayKey=d=>'), 'Today Tasks must use device-local date parts rather than locale-dependent date formatting');
assert(html.includes("N.listPersistentTasks(false)"), 'Today Tasks must read persistent native task records');
assert(html.includes("on('refreshTodayTasks',refreshTodayTasks)"), 'Today Tasks refresh control must be wired');
assert(html.includes('refreshTodayTasks();'), 'Today Tasks must load on app startup');
assert(activity.includes('fun listPersistentTasks(unfinishedOnly: Boolean)'), 'Native bridge must expose persistent tasks');
assert(store.includes('"createdAt"') && store.includes('"status"') && store.includes('"description"'), 'Task store must persist date, status and description fields');

assert(html.includes('id="todayHeadlinesPanel"'), 'Today Headlines panel must exist');
assert(html.includes("function refreshTodayHeadlines()"), 'Today Headlines refresh function must exist');
assert(html.includes("N.fetchTodayHeadlines()"), 'Today Headlines must use native RSS bridge');
assert(html.includes("on('refreshTodayHeadlines',refreshTodayHeadlines)"), 'Today Headlines refresh control must be wired');
assert(activity.includes('fun fetchTodayHeadlines(): String'), 'Native bridge must expose Today Headlines RSS');
assert(activity.includes('news.google.com/rss?hl=bn&gl=BD&ceid=BD:bn'), 'Headlines must use Bengali Bangladesh RSS feed');

console.log('Today Tasks contract: PASS');
