/* Rumin AI Web Assistant — secure API-first, with offline safety guides. */
(() => {
  const $ = id => document.getElementById(id);
  const messages = $("messages"), form = $("chat-form"), input = $("chat-input");
  if (!messages || !form || !input) return;
  const status=$("assistant-status"), speak=$("speak-replies"), login=$("google-login"), logout=$("google-logout");
  const account=$("account-status"), saveBtn=$("memory-save"), loadBtn=$("memory-load"), fileInput=$("file-input");
  const fileStatus=$("file-status"), modelSelect=$("model-select");
  const cfg=window.RUMIN_CONFIG||{}, apiBase=String(cfg.apiBaseUrl||"").replace(/\/$/,"");
  const configured=apiBase.startsWith("https://")&&!apiBase.includes("PASTE_")&&String(cfg.googleClientId||"").includes(".apps.googleusercontent.com")&&!String(cfg.googleClientId).startsWith("PASTE_");
  const state={accessToken:"",sessionToken:"",user:null,history:[],chats:[],activeChatId:"",attachment:"",recognition:null};
  const guides=[
    {keys:["gmail","google","জিমেইল","গুগল"],title:"Google / Gmail recovery",url:"https://accounts.google.com/signin/recovery",steps:"১) আগে যে ফোন/কম্পিউটার ও নেটওয়ার্কে Gmail ব্যবহার করতেন সেটি ব্যবহার করুন।\n২) Google-এর অফিসিয়াল recovery পেজে যান এবং যতটা সম্ভব সঠিক তথ্য দিন।\n৩) অ্যাকাউন্ট ফিরে পেলে নতুন ইউনিক পাসওয়ার্ড দিন, অচেনা ডিভাইস সাইন-আউট করুন এবং 2-Step Verification চালু করুন।"},
    {keys:["facebook","ফেসবুক"],title:"Facebook hacked account",url:"https://www.facebook.com/hacked",steps:"১) Facebook-এর অফিসিয়াল hacked পেজ খুলুন।\n২) আপনার অ্যাকাউন্ট শনাক্ত করে স্ক্রিনের নির্দেশনা অনুসরণ করুন।\n৩) অ্যাকাউন্ট ফিরে পেলে ইমেইল/ফোন, লগইন সেশন ও 2FA যাচাই করুন।"},
    {keys:["instagram","ইনস্টাগ্রাম"],title:"Instagram account recovery",url:"https://www.instagram.com/hacked/",steps:"১) Instagram-এর অফিসিয়াল hacked পেজে যান।\n২) hacked account বা login issue-এর উপযুক্ত ধাপ নির্বাচন করুন।\n৩) ফিরে পেলে Login Activity পরীক্ষা করে 2FA চালু করুন।"},
    {keys:["whatsapp","হোয়াটসঅ্যাপ","হোয়াটসঅ্যাপ"],title:"WhatsApp account safety",url:"https://faq.whatsapp.com/",steps:"১) নিজের ফোন নম্বর দিয়ে আবার রেজিস্টার করার চেষ্টা করুন।\n২) SMS/কলের verification code কাউকে দেবেন না।\n৩) Two-step verification PIN চালু করুন এবং WhatsApp-এর অফিসিয়াল Help Center দেখুন।"}
  ];
  const secretWords=["password","পাসওয়ার্ড","otp","ওটিপি","verification code","রিকভারি কোড","recovery code","2fa code"];
  function addMessage(text,who="bot",link=null){
    const item=document.createElement("div");item.className="message "+who;
    const label=document.createElement("strong");label.textContent=who==="user"?"আপনি":"Rumin";
    const p=document.createElement("p");p.textContent=text;item.append(label,p);
    if(link){const a=document.createElement("a");a.href=link;a.target="_blank";a.rel="noopener noreferrer";a.textContent="অফিসিয়াল রিকভারি পেজ খুলুন ↗";item.append(a);}
    messages.append(item);messages.scrollTop=messages.scrollHeight;
    if(who==="bot"&&speak?.checked&&"speechSynthesis"in window){speechSynthesis.cancel();const u=new SpeechSynthesisUtterance(text);u.lang=/[\u0980-\u09FF]/.test(text)?"bn-BD":"en-US";speechSynthesis.speak(u);}
  }
  function chatsKey(){return "rumin-web-chats-"+(state.user?.email||"guest");}
  function activeChat(){return state.chats.find(c=>c.id===state.activeChatId);}
  function updateChatSelector(){
    const select=$("chat-select");if(!select)return;
    while(select.firstChild)select.removeChild(select.firstChild);
    state.chats.forEach(chat=>{const option=document.createElement("option");option.value=chat.id;option.textContent=chat.title||"নতুন চ্যাট";select.append(option);});
    select.value=state.activeChatId;
  }
  function saveHistory(){
    try{
      let chat=activeChat();
      if(!chat){chat={id:String(Date.now()),title:"নতুন চ্যাট",messages:[],updatedAt:new Date().toISOString()};state.chats.unshift(chat);state.activeChatId=chat.id;}
      chat.messages=state.history.slice(-100);chat.updatedAt=new Date().toISOString();
      const first=chat.messages.find(m=>m.role==="user");
      if(first)chat.title=first.text.slice(0,34)+(first.text.length>34?"…":"");else chat.title="নতুন চ্যাট";
      state.chats=state.chats.slice(0,40);
      localStorage.setItem(chatsKey(),JSON.stringify(state.chats));
      updateChatSelector();
    }catch(_){}
  }
  function loadChats(){
    try{state.chats=JSON.parse(localStorage.getItem(chatsKey())||"[]");if(!Array.isArray(state.chats))state.chats=[];}catch(_){state.chats=[];}
    if(!state.chats.length){state.chats=[{id:String(Date.now()),title:"নতুন চ্যাট",messages:[],updatedAt:new Date().toISOString()}];}
    state.activeChatId=state.chats[0].id;state.history=Array.isArray(state.chats[0].messages)?state.chats[0].messages:[];
    renderHistory();updateChatSelector();saveHistory();
  }
  function renderHistory(){
    messages.querySelectorAll(".message:not(:first-child)").forEach(n=>n.remove());
    state.history.forEach(m=>addMessage(m.text,m.role==="user"?"user":"bot"));
  }
  function record(text,role){
    state.history.push({role,text:String(text).slice(0,12000),time:new Date().toISOString()});
    state.history=state.history.slice(-100);saveHistory();
  }
  function startNewChat(){
    saveHistory();
    const chat={id:String(Date.now())+Math.random().toString(36).slice(2,7),title:"নতুন চ্যাট",messages:[],updatedAt:new Date().toISOString()};
    state.chats.unshift(chat);state.activeChatId=chat.id;state.history=[];saveHistory();renderHistory();
  }
  function localAnswer(raw){
    const q=raw.toLowerCase();
    if(secretWords.some(w=>q.includes(w)))return {text:"নিরাপত্তার জন্য এখানে কোনো পাসওয়ার্ড, OTP, verification code, recovery code বা 2FA কোড লিখবেন না। এগুলো শুধু সংশ্লিষ্ট সেবার অফিসিয়াল অ্যাপ/ওয়েবসাইটে দিন। আপনার প্রশ্নটি কোড ছাড়া আবার লিখুন।"};
    const g=guides.find(x=>x.keys.some(k=>q.includes(k)));
    if(g&&/(hack|হ্যাক|চুরি|ঢুকতে পারি না|লগইন|recover|রিকভার|ফিরে পেতে|অ্যাকাউন্ট)/i.test(q))return {text:g.title+" — নিরাপদ করণীয়:\n"+g.steps,link:g.url};
    if(/(হ্যাক|hacked|account recovery|রিকভারি|রিকভার)/i.test(q))return {text:"কোন সেবার অ্যাকাউন্টে সমস্যা হয়েছে—Google/Gmail, Facebook, Instagram নাকি WhatsApp? শুধু সেবার নাম বলুন। পাসওয়ার্ড বা OTP দেবেন না।"};
    if(/(prompt|প্রম্পট|শিখতে|শেখাও|chatgpt|gemini|ai tool|এআই টুল)/i.test(q))return {text:"ভালো Prompt-এর চারটি অংশ: (১) কাজ, (২) প্রেক্ষাপট, (৩) পছন্দের ফরম্যাট, (৪) সীমাবদ্ধতা। উদাহরণ: “আমি ছোট ব্যবসা চালাই। দৈনিক বিক্রির হিসাব রাখার জন্য বাংলায় একটি টেবিল তৈরি করুন।” আপনি কোন কাজটি শিখতে চান?"};
    return {text:"আপনার প্রশ্ন পেয়েছি। পূর্ণ AI উত্তর পেতে Google দিয়ে লগইন এবং প্রশাসকের API সেটআপ প্রয়োজন। আপাতত আমি নিরাপদ অ্যাকাউন্ট রিকভারি ও AI শেখার গাইড দিতে পারি।"};
  }
  async function api(path,body,auth=true){
    if(!configured)throw new Error("API_NOT_CONFIGURED");
    const headers={"Content-Type":"application/json"};
    if(auth&&state.sessionToken)headers.Authorization="Bearer "+state.sessionToken;
    const response=await fetch(apiBase+path,{method:"POST",headers,body:JSON.stringify(body),mode:"cors",signal:AbortSignal.timeout(35000)});
    const data=await response.json().catch(()=>({ok:false,message:"Server response could not be read."}));
    if(response.status===401&&auth){
      state.sessionToken="";state.user=null;sessionStorage.removeItem("rumin-web-session");updateAccount();
      throw new Error("আপনার লগইন সেশনের মেয়াদ শেষ হয়েছে। আবার Google দিয়ে লগইন করুন।");
    }
    if(!response.ok||!data.ok)throw new Error(data.message||data.code||"Request failed");
    return data;
  }
  function updateAccount(){
    if(state.user){
      account.textContent=state.user.email+(state.user.role==="owner"?" · Owner":"");
      login.hidden=true;logout.hidden=false;saveBtn.disabled=false;loadBtn.disabled=false;
      if(state.user.role==="owner"){modelSelect.hidden=false;loadAdminConfig();}
      else modelSelect.hidden=true;
    }else{
      account.textContent="Guest";login.hidden=false;logout.hidden=true;saveBtn.disabled=true;loadBtn.disabled=true;modelSelect.hidden=true;
    }
  }
  async function signIn(){
    if(!configured){status.textContent="Google Login চালু করতে site/config.js-এ OAuth Client ID ও Cloud Run API URL সেট করতে হবে।";return;}
    if(!window.google?.accounts?.oauth2){status.textContent="Google Sign-In library লোড হয়নি। পেজ refresh করে আবার চেষ্টা করুন।";return;}
    status.textContent="Google sign-in খুলছে…";
    const client=google.accounts.oauth2.initTokenClient({
      client_id:cfg.googleClientId,scope:"openid email profile",
      callback:async token=>{
        if(token.error){status.textContent="Google sign-in বাতিল হয়েছে।";return;}
        try{
          state.accessToken=token.access_token;
          const result=await api("/v1/auth/google",{googleAccessToken:state.accessToken},false);
          state.sessionToken=result.sessionToken;state.user=result.user;
          sessionStorage.setItem("rumin-web-session",JSON.stringify({sessionToken:state.sessionToken,user:state.user,expiresAt:result.expiresAt}));
          loadChats();updateAccount();
          status.textContent="নিরাপদে লগইন হয়েছে।";
        }catch(e){status.textContent="লগইন হয়নি: "+e.message;}
      }
    });
    client.requestAccessToken({prompt:"select_account"});
  }
  async function signOut(){
    try{if(state.sessionToken)await api("/v1/auth/logout",{});}catch(_){}
    state.sessionToken="";state.user=null;state.accessToken="";sessionStorage.removeItem("rumin-web-session");
    loadChats();updateAccount();status.textContent="লগআউট হয়েছে।";
  }
  async function loadAdminConfig(){
    try{const c=await api("/v1/admin/config",{});while(modelSelect.firstChild)modelSelect.removeChild(modelSelect.firstChild);c.models.forEach(m=>{const o=document.createElement("option");o.value=m;o.textContent=m;modelSelect.append(o);});modelSelect.value=c.defaultModel;}
    catch(e){status.textContent="Owner settings: "+e.message;}
  }
  async function submit(raw){
    let value=(raw||"").trim();if(!value)return;
    if(state.attachment){value+="\n\n[সংযুক্ত ফাইলের লেখা]\n"+state.attachment;state.attachment="";fileStatus.textContent="";}
    addMessage(value,"user");record(value,"user");input.value="";status.textContent="উত্তর তৈরি হচ্ছে…";
    if(!state.sessionToken){const local=localAnswer(value);addMessage(local.text,"bot",local.link);record(local.text,"model");status.textContent="Guest mode — Google Login করলে পূর্ণ AI ব্যবহার করা যাবে।";return;}
    try{
      const hist=state.history.slice(-11,-1).map(m=>({role:m.role==="user"?"user":"model",text:m.text}));
      const result=await api("/v1/chat",{message:value,history:hist,model:modelSelect.value||undefined});
      addMessage(result.answer,"bot");record(result.answer,"model");status.textContent="AI Provider: "+result.model+" · আজ বাকি "+result.remaining+"টি অনুরোধ";
    }catch(e){addMessage("AI Provider error: "+e.message,"bot");record("AI Provider error: "+e.message,"model");status.textContent="AI Provider সাময়িকভাবে অনুপলব্ধ।";}
  }
  form.addEventListener("submit",e=>{e.preventDefault();submit(input.value);});
  document.querySelectorAll("[data-prompt]").forEach(b=>b.addEventListener("click",()=>{input.value=b.getAttribute("data-prompt");submit(input.value);}));
  login?.addEventListener("click",signIn);logout?.addEventListener("click",signOut);
  modelSelect?.addEventListener("change",async()=>{try{const result=await api("/v1/admin/config",{action:"set-model",model:modelSelect.value});status.textContent="Owner setting saved: "+result.model;}catch(e){status.textContent="Model setting save failed: "+e.message;}});
  $("new-chat")?.addEventListener("click",startNewChat);
  $("chat-select")?.addEventListener("change",()=>{const selected=state.chats.find(c=>c.id===$("chat-select").value);if(!selected)return;state.activeChatId=selected.id;state.history=selected.messages||[];renderHistory();updateChatSelector();});
  $("clear-chat")?.addEventListener("click",()=>{if(!confirm("এই ব্রাউজারের বর্তমান চ্যাট ইতিহাস মুছবেন?"))return;state.history=[];saveHistory();messages.querySelectorAll(".message:not(:first-child)").forEach(n=>n.remove());});
  fileInput?.addEventListener("change",async()=>{
    const f=fileInput.files?.[0];if(!f)return;
    if(f.size>6000) {fileStatus.textContent="ফাইল 6 KB-এর বেশি; ছোট ফাইল বেছে নিন।";return;}
    if(!/\.(txt|md|csv|json|log)$/i.test(f.name)){fileStatus.textContent="এই সংস্করণে শুধু TXT, MD, CSV, JSON ও LOG ফাইল পড়া যায়।";return;}
    state.attachment=await f.text();fileStatus.textContent=f.name+" যুক্ত হয়েছে ("+state.attachment.length+" অক্ষর)।";fileInput.value="";
  });
  function b64(bytes){const a=new Uint8Array(bytes);let binary="";for(let i=0;i<a.length;i+=0x8000)binary+=String.fromCharCode(...a.subarray(i,i+0x8000));return btoa(binary);}
  function unb64(s){return Uint8Array.from(atob(s),c=>c.charCodeAt(0));}
  async function encryptMemory(passphrase){
    const salt=crypto.getRandomValues(new Uint8Array(16)),wrapIv=crypto.getRandomValues(new Uint8Array(12)),iv=crypto.getRandomValues(new Uint8Array(12)),iterations=310000;
    const material=await crypto.subtle.importKey("raw",new TextEncoder().encode(passphrase),"PBKDF2",false,["deriveKey"]);
    const wrapping=await crypto.subtle.deriveKey({name:"PBKDF2",salt,iterations,hash:"SHA-256"},material,{name:"AES-GCM",length:256},false,["encrypt"]);
    const rawKey=crypto.getRandomValues(new Uint8Array(32));
    const dataKey=await crypto.subtle.importKey("raw",rawKey,{name:"AES-GCM"},false,["encrypt","decrypt"]);
    const plain=new TextEncoder().encode(JSON.stringify({chats:state.chats.slice(0,40),activeChatId:state.activeChatId,savedAt:new Date().toISOString()}));
    const ciphertext=await crypto.subtle.encrypt({name:"AES-GCM",iv},dataKey,plain);
    const wrapped=await crypto.subtle.encrypt({name:"AES-GCM",iv:wrapIv},wrapping,rawKey);
    return {format:"rumin-web-memory-encrypted",version:1,iv:b64(iv),ciphertext:b64(ciphertext),wrappedKey:{kdf:"PBKDF2WithHmacSHA256",iterations,salt:b64(salt),iv:b64(wrapIv),ciphertext:b64(wrapped)}};
  }
  async function decryptMemory(env,passphrase){
    const w=env.wrappedKey,material=await crypto.subtle.importKey("raw",new TextEncoder().encode(passphrase),"PBKDF2",false,["deriveKey"]);
    const wrapping=await crypto.subtle.deriveKey({name:"PBKDF2",salt:unb64(w.salt),iterations:w.iterations,hash:"SHA-256"},material,{name:"AES-GCM",length:256},false,["decrypt"]);
    const rawKey=await crypto.subtle.decrypt({name:"AES-GCM",iv:unb64(w.iv)},wrapping,unb64(w.ciphertext));
    const dataKey=await crypto.subtle.importKey("raw",rawKey,{name:"AES-GCM"},false,["decrypt"]);
    const plain=await crypto.subtle.decrypt({name:"AES-GCM",iv:unb64(env.iv)},dataKey,unb64(env.ciphertext));
    return JSON.parse(new TextDecoder().decode(plain));
  }
  saveBtn?.addEventListener("click",async()=>{
    const pass=prompt("Drive Memory Password দিন (কমপক্ষে ১০ অক্ষর)। এটি সার্ভারে পাঠানো হবে না:");
    if(!pass)return;if(pass.length<10){status.textContent="Password কমপক্ষে ১০ অক্ষরের হতে হবে।";return;}
    try{const envelope=await encryptMemory(pass);await api("/v1/memory",{operation:"save",envelope});status.textContent="Encrypted Drive Memory সংরক্ষিত হয়েছে।";}catch(e){status.textContent="Drive Memory save failed: "+e.message;}
  });
  loadBtn?.addEventListener("click",async()=>{
    const pass=prompt("Drive Memory Password দিন। এটি সার্ভারে পাঠানো হবে না:");
    if(!pass)return;if(pass.length<10){status.textContent="Drive Memory Password কমপক্ষে ১০ অক্ষরের হতে হবে।";return;}
    try{const result=await api("/v1/memory",{operation:"load"});const restored=await decryptMemory(result.envelope,pass);if(Array.isArray(restored.chats)){state.chats=restored.chats.slice(0,40);state.activeChatId=restored.activeChatId||state.chats[0]?.id||"";const active=activeChat();state.history=active?.messages||[];}else if(Array.isArray(restored.history)){state.chats=[{id:String(Date.now()),title:"Restored memory",messages:restored.history.slice(-100),updatedAt:new Date().toISOString()}];state.activeChatId=state.chats[0].id;state.history=state.chats[0].messages;}else throw new Error("Memory format invalid");saveHistory();renderHistory();status.textContent="Drive Memory পড়া ও decrypt করা হয়েছে।";}
    catch(e){status.textContent="Drive Memory restore failed: "+e.message;}
  });
  const SR=window.SpeechRecognition||window.webkitSpeechRecognition;
  const start=$("voice-start"),stop=$("voice-stop");
  if(SR&&start){state.recognition=new SR();state.recognition.lang="bn-BD";state.recognition.interimResults=false;state.recognition.onstart=()=>{status.textContent="শুনছি…";start.disabled=true;stop.disabled=false;};state.recognition.onresult=e=>{input.value=e.results[0][0].transcript;submit(input.value);};state.recognition.onerror=e=>{status.textContent="ভয়েস ইনপুট: "+e.error;};state.recognition.onend=()=>{start.disabled=false;stop.disabled=true;};start.addEventListener("click",()=>{try{state.recognition.start();}catch(_){status.textContent="মাইক্রোফোন ইতিমধ্যে চালু আছে।";}});stop?.addEventListener("click",()=>state.recognition.stop());}
  else if(start){start.disabled=true;start.title="এই ব্রাউজারে ভয়েস ইনপুট সমর্থিত নয়";}
  stop?.addEventListener("click",()=>window.speechSynthesis?.cancel());
  try{const saved=JSON.parse(sessionStorage.getItem("rumin-web-session")||"null");if(saved?.sessionToken&&saved?.user&&saved?.expiresAt&&Date.parse(saved.expiresAt)>Date.now()){state.sessionToken=saved.sessionToken;state.user=saved.user;loadChats();}else{sessionStorage.removeItem("rumin-web-session");}}catch(_){sessionStorage.removeItem("rumin-web-session");}
  if(!state.user){loadChats();}
  updateAccount();
  if(!configured)status.textContent="সেটআপ বাকি: Google OAuth Client ID ও Cloud Run API URL config.js-এ যোগ করতে হবে।";
})();
