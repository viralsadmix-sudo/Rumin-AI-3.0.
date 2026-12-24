/* Rumin AI website assistant.
 * This is a browser-side starter: no passwords, OTPs or recovery codes are collected.
 * A real AI provider must be connected through a protected server endpoint; never put API keys here.
 */
(() => {
  const $ = (id) => document.getElementById(id);
  const messages = $("messages");
  const form = $("chat-form");
  const input = $("chat-input");
  const status = $("assistant-status");
  const speakToggle = $("speak-replies");
  const voiceStart = $("voice-start");
  const voiceStop = $("voice-stop");
  if (!messages || !form || !input) return;

  const guides = [
    {keys:["gmail","google","জিমেইল","গুগল"], title:"Google / Gmail recovery", url:"https://accounts.google.com/signin/recovery", steps:"১) আগে যে ফোন/কম্পিউটার ও নেটওয়ার্কে Gmail ব্যবহার করতেন সেটি ব্যবহার করুন।\n২) Google-এর অফিসিয়াল recovery পেজে যান এবং যতটা সম্ভব সঠিক তথ্য দিন।\n৩) অ্যাকাউন্ট ফিরে পেলে নতুন ইউনিক পাসওয়ার্ড দিন, অচেনা ডিভাইস সাইন-আউট করুন এবং 2-Step Verification চালু করুন।"},
    {keys:["facebook","ফেসবুক"], title:"Facebook hacked account", url:"https://www.facebook.com/hacked", steps:"১) Facebook-এর অফিসিয়াল hacked পেজ খুলুন।\n২) আপনার অ্যাকাউন্ট শনাক্ত করে স্ক্রিনের নির্দেশনা অনুসরণ করুন।\n৩) অ্যাকাউন্ট ফিরে পেলে ইমেইল/ফোন, লগইন সেশন ও 2FA যাচাই করুন।"},
    {keys:["instagram","ইনস্টাগ্রাম"], title:"Instagram account recovery", url:"https://www.instagram.com/hacked/", steps:"১) Instagram-এর অফিসিয়াল hacked পেজে যান।\n২) hacked account বা login issue-এর উপযুক্ত ধাপ নির্বাচন করুন।\n৩) ফিরে পেলে Login Activity পরীক্ষা করে 2FA চালু করুন।"},
    {keys:["whatsapp","হোয়াটসঅ্যাপ","হোয়াটসঅ্যাপ"], title:"WhatsApp account safety", url:"https://faq.whatsapp.com/", steps:"১) নিজের ফোন নম্বর দিয়ে আবার রেজিস্টার করার চেষ্টা করুন।\n২) SMS/কলের verification code কাউকে দেবেন না।\n৩) Two-step verification PIN চালু করুন এবং WhatsApp-এর অফিসিয়াল Help Center দেখুন।"}
  ];
  const safetyWords = ["password","পাসওয়ার্ড","otp","ওটিপি","verification code","রিকভারি কোড","recovery code","2fa code"];
  function addMessage(text, who="bot", link=null) {
    const item = document.createElement("div");
    item.className = "message " + who;
    const label = document.createElement("strong");
    label.textContent = who === "user" ? "আপনি" : "Rumin";
    const body = document.createElement("p");
    body.textContent = text;
    item.append(label, body);
    if (link) {
      const anchor = document.createElement("a");
      anchor.href = link.url; anchor.target = "_blank"; anchor.rel = "noopener noreferrer";
      anchor.textContent = link.label || "অফিসিয়াল সহায়তা পেজ খুলুন ↗";
      item.append(anchor);
    }
    messages.append(item);
    messages.scrollTop = messages.scrollHeight;
    if (who === "bot" && speakToggle.checked && "speechSynthesis" in window) {
      window.speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = /[\u0980-\u09FF]/.test(text) ? "bn-BD" : "en-US";
      window.speechSynthesis.speak(utterance);
    }
  }
  function answerFor(raw) {
    const q = raw.toLowerCase();
    if (safetyWords.some(word => q.includes(word))) {
      return {text:"নিরাপত্তার জন্য এখানে কোনো পাসওয়ার্ড, OTP, verification code, recovery code বা 2FA কোড লিখবেন না। এগুলো শুধু সংশ্লিষ্ট সেবার অফিসিয়াল অ্যাপ/ওয়েবসাইটে দিন। আপনার প্রশ্নটি কোড ছাড়া আবার লিখুন।"};
    }
    const guide = guides.find(item => item.keys.some(key => q.includes(key)));
    if (guide && /(hack|হ্যাক|চুরি|ঢুকতে পারি না|লগইন|recover|রিকভার|ফিরে পেতে|অ্যাকাউন্ট)/i.test(q)) {
      return {text:guide.title + " — নিরাপদ করণীয়:\n" + guide.steps, link:{url:guide.url}};
    }
    if (/(হ্যাক|hacked|account recovery|রিকভারি|রিকভার)/i.test(q)) {
      return {text:"কোন সেবার অ্যাকাউন্টে সমস্যা হয়েছে—Google/Gmail, Facebook, Instagram নাকি WhatsApp? শুধু সেবার নাম বলুন। আমি অফিসিয়াল রিকভারি পদ্ধতি দেখাব। পাসওয়ার্ড বা OTP দেবেন না।"};
    }
    if (/(prompt|প্রম্পট|শিখতে|শেখাও|chatgpt|gemini|ai tool|এআই টুল)/i.test(q)) {
      return {text:"AI শেখার সহজ নিয়ম: (১) কী কাজ চান বলুন, (২) প্রয়োজনীয় প্রেক্ষাপট দিন, (৩) উত্তর কোন ফরম্যাটে চান জানান, (৪) উত্তর যাচাই করুন। উদাহরণ: “আমি ছোট ব্যবসা চালাই। দৈনিক বিক্রির হিসাব রাখার জন্য বাংলায় একটি সহজ টেবিলের নমুনা তৈরি করুন।” আপনি কোন কাজটি শিখতে চান?"};
    }
    return {text:"আমি আপনার প্রশ্নটি পেয়েছি। এই ওয়েব সংস্করণে এখনো পূর্ণ AI সার্ভার সংযুক্ত হয়নি, তাই আমি সীমিত নিরাপত্তা ও শেখার গাইড দিতে পারি। বাস্তব AI উত্তর চালু করতে নিরাপদ backend ও AI provider সংযোগ প্রয়োজন। আপনি চাইলে আপনার প্রশ্নটি Gmail/Facebook/Instagram/WhatsApp recovery বা AI শেখা—এই বিষয়গুলোর মধ্যে নির্দিষ্ট করে লিখুন।"};
  }
  async function submit(text) {
    const value = (text || "").trim();
    if (!value) return;
    addMessage(value, "user");
    input.value = "";
    status.textContent = "উত্তর তৈরি হচ্ছে…";
    const result = answerFor(value);
    addMessage(result.text, "bot", result.link ? {url:result.link.url,label:"অফিসিয়াল রিকভারি পেজ খুলুন ↗"} : null);
    status.textContent = "সহায়তার জন্য প্রস্তুত";
  }
  form.addEventListener("submit", event => { event.preventDefault(); submit(input.value); });
  document.querySelectorAll("[data-prompt]").forEach(button => button.addEventListener("click", () => {
    const prompt = button.getAttribute("data-prompt");
    input.value = prompt;
    submit(prompt);
  }));

  const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
  let recognition = null;
  if (SpeechRecognition) {
    recognition = new SpeechRecognition();
    recognition.lang = "bn-BD";
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;
    recognition.onstart = () => { status.textContent = "শুনছি…"; voiceStart.disabled = true; voiceStop.disabled = false; };
    recognition.onresult = event => { const transcript = event.results[0][0].transcript; input.value = transcript; submit(transcript); };
    recognition.onerror = event => { status.textContent = "ভয়েস ইনপুট: " + event.error; };
    recognition.onend = () => { voiceStart.disabled = false; voiceStop.disabled = true; if (status.textContent === "শুনছি…") status.textContent = "সহায়তার জন্য প্রস্তুত"; };
    voiceStart.addEventListener("click", () => { try { recognition.start(); } catch (_) { status.textContent = "মাইক্রোফোন ইতিমধ্যে চালু আছে"; } });
    voiceStop.addEventListener("click", () => recognition.stop());
  } else {
    voiceStart.disabled = true;
    voiceStart.title = "এই ব্রাউজারে Speech Recognition সমর্থিত নয়";
    status.textContent = "এই ব্রাউজারে ভয়েস ইনপুট সমর্থিত নয়; টাইপ করে কথা বলুন";
  }
  voiceStop.addEventListener("click", () => { if (window.speechSynthesis) window.speechSynthesis.cancel(); });
})();