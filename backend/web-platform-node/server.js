import crypto from "node:crypto";
import express from "express";
import { Firestore, FieldValue } from "@google-cloud/firestore";
import { google } from "googleapis";
import { Readable } from "node:stream";

const app=express();
app.disable("x-powered-by");
app.use(express.json({limit:"10mb"}));
const allowedOrigins=(process.env.RUMIN_WEB_ORIGINS||"").split(",").map(x=>x.trim()).filter(Boolean);
app.use((req,res,next)=>{
  const origin=req.headers.origin;
  if(origin && allowedOrigins.includes(origin)){
    res.setHeader("Access-Control-Allow-Origin",origin);
    res.setHeader("Vary","Origin");
    res.setHeader("Access-Control-Allow-Headers","Authorization,Content-Type");
    res.setHeader("Access-Control-Allow-Methods","GET,POST,PUT,OPTIONS");
  }
  res.setHeader("Cache-Control","no-store");
  res.setHeader("X-Content-Type-Options","nosniff");
  if(req.method==="OPTIONS") return res.sendStatus(204);
  next();
});
const db=new Firestore(process.env.GOOGLE_CLOUD_PROJECT?{projectId:process.env.GOOGLE_CLOUD_PROJECT}:undefined);
const sessions=db.collection("rumin_web_sessions");
const PORT=Number(process.env.PORT||8080);
const CLIENT_ID=process.env.RUMIN_WEB_GOOGLE_CLIENT_ID||"";
const OWNER_EMAILS=(process.env.RUMIN_OWNER_EMAILS||"").split(",").map(x=>x.trim().toLowerCase()).filter(Boolean);
const ROOT_ID=process.env.RUMIN_DRIVE_ROOT_FOLDER_ID||"";
const GEMINI_KEY=process.env.RUMIN_WEB_GEMINI_API_KEY||"";
const MODELS=["gemini-2.5-flash","gemini-2.0-flash"];
let drivePromise;
function hash(v){return crypto.createHash("sha256").update(String(v)).digest("hex");}
function fail(res,status,code,message){return res.status(status).json({ok:false,code,message});}
function drive(){
  if(!drivePromise){
    const id=process.env.RUMIN_ADMIN_OAUTH_CLIENT_ID, secret=process.env.RUMIN_ADMIN_OAUTH_CLIENT_SECRET, refresh=process.env.RUMIN_ADMIN_DRIVE_REFRESH_TOKEN;
    if(!id||!secret||!refresh) throw new Error("Admin Drive credentials are not configured.");
    const auth=new google.auth.OAuth2(id,secret);auth.setCredentials({refresh_token:refresh});
    drivePromise=Promise.resolve(google.drive({version:"v3",auth}));
  }
  return drivePromise;
}
async function identity(accessToken){
  if(!accessToken||accessToken.length>8192) throw new Error("Google access token is missing.");
  const info=await fetch("https://oauth2.googleapis.com/tokeninfo?access_token="+encodeURIComponent(accessToken),{signal:AbortSignal.timeout(10000)});
  if(!info.ok) throw new Error("Google token is invalid or expired.");
  const token=await info.json();
  if(token.aud!==CLIENT_ID && token.azp!==CLIENT_ID) throw new Error("Google OAuth client does not match.");
  const response=await fetch("https://www.googleapis.com/oauth2/v3/userinfo",{headers:{Authorization:"Bearer "+accessToken},signal:AbortSignal.timeout(10000)});
  if(!response.ok) throw new Error("Google identity verification failed.");
  const user=await response.json();
  if(!user.sub||!user.email||user.email_verified!==true) throw new Error("A verified Google account is required.");
  return user;
}
async function auth(req,res,next){
  try{
    const token=(req.headers.authorization||"").replace(/^Bearer /,"");
    if(token.length<32||token.length>256) return fail(res,401,"AUTH_REQUIRED","Please sign in again.");
    const ref=sessions.doc(hash(token)), snap=await ref.get();
    if(!snap.exists||snap.data().expiresAt.toMillis()<Date.now()) return fail(res,401,"SESSION_EXPIRED","Your session expired. Please sign in again.");
    req.user={...snap.data(),sessionRef:ref};next();
  }catch(e){console.error("session verification",e.message);fail(res,503,"AUTH_UNAVAILABLE","Sign-in service is temporarily unavailable.");}
}
async function rootFolderId(){
  if(ROOT_ID)return ROOT_ID;
  const ref=db.collection("rumin_web_config").doc("drive-root");
  const snap=await ref.get();
  if(snap.exists&&snap.data().folderId)return snap.data().folderId;
  const d=await drive();
  const created=await d.files.create({requestBody:{name:"Rumin AI Central Memory",mimeType:"application/vnd.google-apps.folder"},fields:"id"});
  await ref.set({folderId:created.data.id,createdAt:FieldValue.serverTimestamp()},{merge:true});
  return created.data.id;
}
async function accountFolder(userHash){
  const d=await drive(),rootId=await rootFolderId();
  const q=[`'${rootId.replaceAll("'","\\'")}' in parents`,"mimeType='application/vnd.google-apps.folder'","trashed=false",`name='web-u-${userHash}'`].join(" and ");
  const found=await d.files.list({q,pageSize:1,fields:"files(id,name)"});
  if(found.data.files?.length)return found.data.files[0].id;
  const created=await d.files.create({requestBody:{name:"web-u-"+userHash,mimeType:"application/vnd.google-apps.folder",parents:[rootId]},fields:"id"});
  return created.data.id;
}
function validWebEnvelope(v){
  if(!v||v.format!=="rumin-web-memory-encrypted"||v.version!==1||typeof v.iv!=="string"||typeof v.ciphertext!=="string")return false;
  const w=v.wrappedKey||{};
  if(w.kdf!=="PBKDF2WithHmacSHA256"||!Number.isInteger(w.iterations)||w.iterations<100000||w.iterations>1000000)return false;
  try{
    const iv=Buffer.from(v.iv,"base64"),cipher=Buffer.from(v.ciphertext,"base64"),salt=Buffer.from(w.salt||"","base64"),wrapIv=Buffer.from(w.iv||"","base64"),wrapped=Buffer.from(w.ciphertext||"","base64");
    return iv.length===12&&cipher.length>=16&&cipher.length<=8*1024*1024&&salt.length===16&&wrapIv.length===12&&wrapped.length===48;
  }catch(_){return false;}
}
app.get("/healthz",(_req,res)=>{
  const driveReady=!!process.env.RUMIN_ADMIN_OAUTH_CLIENT_ID&&!!process.env.RUMIN_ADMIN_OAUTH_CLIENT_SECRET&&!!process.env.RUMIN_ADMIN_DRIVE_REFRESH_TOKEN;
  const googleReady=!!CLIENT_ID,aiReady=!!GEMINI_KEY;
  res.status(googleReady&&aiReady&&driveReady?200:503).json({ok:googleReady&&aiReady&&driveReady,service:"rumin-web-platform-api",googleConfigured:googleReady,aiConfigured:aiReady,driveConfigured:driveReady,ownerConfigured:OWNER_EMAILS.length>0});
});
app.post("/v1/auth/google",async(req,res)=>{
  try{
    if(!CLIENT_ID)return fail(res,503,"GOOGLE_NOT_CONFIGURED","Google Login is not configured by the administrator.");
    const user=await identity(req.body?.googleAccessToken);
    const role=OWNER_EMAILS.includes(user.email.toLowerCase())?"owner":"user";
    const token=crypto.randomBytes(48).toString("base64url"), expiresAt=new Date(Date.now()+12*60*60*1000);
    await sessions.doc(hash(token)).set({userHash:hash(user.sub),email:user.email.toLowerCase(),name:user.name||"",picture:user.picture||"",role,expiresAt,createdAt:FieldValue.serverTimestamp()});
    res.json({ok:true,sessionToken:token,user:{email:user.email,name:user.name||"",picture:user.picture||"",role},expiresAt:expiresAt.toISOString()});
  }catch(e){fail(res,401,"GOOGLE_AUTH_FAILED",e.message||"Google sign-in failed.");}
});
app.post("/v1/auth/logout",auth,async(req,res)=>{await req.user.sessionRef.delete();res.json({ok:true,signedOut:true});});
app.post("/v1/chat",auth,async(req,res)=>{
  try{
    const prompt=String(req.body?.message||"").trim();
    if(!prompt||prompt.length>8000)return fail(res,400,"PROMPT_INVALID","Message must be 1–8,000 characters.");
    if(!GEMINI_KEY)return fail(res,503,"AI_NOT_CONFIGURED","AI Provider is not configured yet.");
    const countRef=db.collection("rumin_web_usage").doc(req.user.userHash+"-"+new Date().toISOString().slice(0,10));
    const usage=await db.runTransaction(async tx=>{
      const snap=await tx.get(countRef), used=snap.exists?Number(snap.data().count||0):0;
      if(used>=60)return {limited:true,used};
      tx.set(countRef,{count:used+1,updatedAt:FieldValue.serverTimestamp()},{merge:true});
      return {limited:false,used};
    });
    if(usage.limited)return fail(res,429,"RATE_LIMIT","Daily chat limit reached.");
    const used=usage.used;
    const configSnap=await db.collection("rumin_web_config").doc("global").get();
    const configuredModel=configSnap.exists?configSnap.data().model:MODELS[0];
    const model=MODELS.includes(configuredModel)?configuredModel:MODELS[0];
    const history=Array.isArray(req.body?.history)?req.body.history.slice(-10).filter(m=>m&&["user","model"].includes(m.role)&&typeof m.text==="string").map(m=>({role:m.role,parts:[{text:m.text.slice(0,4000)}]})):[];
    history.push({role:"user",parts:[{text:prompt}]});
    const response=await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${encodeURIComponent(GEMINI_KEY)}`,{
      method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({systemInstruction:{parts:[{text:"You are Rumin AI, a careful Bengali-first personal assistant. Reply in the user's language. Be honest when uncertain and label assumptions. Never ask for passwords, OTPs, recovery codes or API secrets. Never claim a device action happened without confirmation from an authenticated device bridge."}]},contents:history,generationConfig:{temperature:0.6,maxOutputTokens:1400}}),signal:AbortSignal.timeout(30000)
    });
    if(!response.ok){console.error("Gemini status",response.status);return fail(res,502,"AI_PROVIDER_ERROR","AI Provider এখন উত্তর দিতে পারছে না। পরে আবার চেষ্টা করুন.");}
    const data=await response.json(), answer=data.candidates?.[0]?.content?.parts?.map(p=>p.text||"").join("")||"";
    if(!answer)return fail(res,502,"AI_EMPTY_RESPONSE","AI Provider খালি উত্তর দিয়েছে।");
    res.json({ok:true,answer,model,remaining:59-used});
  }catch(e){console.error("chat failed",e.message);fail(res,502,"CHAT_FAILED","উত্তর তৈরি করা যায়নি। আবার চেষ্টা করুন.");}
});
app.post("/v1/memory",auth,async(req,res)=>{
  try{
    if(!process.env.RUMIN_ADMIN_OAUTH_CLIENT_ID||!process.env.RUMIN_ADMIN_OAUTH_CLIENT_SECRET||!process.env.RUMIN_ADMIN_DRIVE_REFRESH_TOKEN)return fail(res,503,"DRIVE_NOT_CONFIGURED","Central Drive OAuth is not configured.");
    const folderId=await accountFolder(req.user.userHash),d=await drive();
    if(req.body?.operation==="save"){
      const envelope=req.body.envelope;
      if(!validWebEnvelope(envelope))return fail(res,400,"ENVELOPE_INVALID","Only a valid client-encrypted memory envelope is accepted.");
      const content=JSON.stringify(envelope);
      if(Buffer.byteLength(content)>8*1024*1024)return fail(res,413,"MEMORY_TOO_LARGE","Encrypted memory is too large.");
      const found=await d.files.list({q:`'${folderId}' in parents and name='web-memory-v1.json.enc' and trashed=false`,pageSize:1,fields:"files(id)"});
      const media={mimeType:"application/json",body:Readable.from([content])};
      const file=found.data.files?.[0];
      const result=file?await d.files.update({fileId:file.id,media,fields:"id,modifiedTime"}):await d.files.create({requestBody:{name:"web-memory-v1.json.enc",mimeType:"application/json",parents:[folderId]},media,fields:"id,modifiedTime"});
      return res.json({ok:true,modifiedTime:result.data.modifiedTime});
    }
    if(req.body?.operation==="load"){
      const found=await d.files.list({q:`'${folderId}' in parents and name='web-memory-v1.json.enc' and trashed=false`,pageSize:1,fields:"files(id,modifiedTime)"});
      const file=found.data.files?.[0];if(!file)return fail(res,404,"MEMORY_NOT_FOUND","No saved memory exists for this account yet.");
      const downloaded=await d.files.get({fileId:file.id,alt:"media"},{responseType:"stream"});
      const chunks=[];let size=0;for await(const chunk of downloaded.data){size+=chunk.length;if(size>8*1024*1024)return fail(res,413,"MEMORY_TOO_LARGE","Stored memory is too large.");chunks.push(Buffer.from(chunk));}
      const envelope=JSON.parse(Buffer.concat(chunks).toString("utf8"));
      if(!validWebEnvelope(envelope))return fail(res,500,"MEMORY_INVALID","Stored encrypted memory format is invalid.");
      return res.json({ok:true,envelope,modifiedTime:file.modifiedTime});
    }
    fail(res,400,"OPERATION_INVALID","Operation must be save or load.");
  }catch(e){console.error("memory error",e.message);fail(res,502,"DRIVE_ERROR","Drive memory could not be accessed.");}
});
app.post("/v1/admin/config",auth,async(req,res)=>{
  if(req.user.role!=="owner")return fail(res,403,"OWNER_REQUIRED","Owner access is required.");
  const ref=db.collection("rumin_web_config").doc("global");
  if(req.body?.action==="set-model"){
    const model=String(req.body.model||"");
    if(!MODELS.includes(model))return fail(res,400,"MODEL_NOT_ALLOWED","That model is not on the approved list.");
    await ref.set({model,updatedAt:FieldValue.serverTimestamp(),updatedBy:req.user.email},{merge:true});
    return res.json({ok:true,model});
  }
  const snap=await ref.get();
  res.json({ok:true,models:MODELS,defaultModel:snap.exists&&MODELS.includes(snap.data().model)?snap.data().model:MODELS[0],aiConfigured:!!GEMINI_KEY,driveConfigured:!!process.env.RUMIN_ADMIN_OAUTH_CLIENT_ID&&!!process.env.RUMIN_ADMIN_OAUTH_CLIENT_SECRET&&!!process.env.RUMIN_ADMIN_DRIVE_REFRESH_TOKEN});
});
app.use((err,_req,res,_next)=>{console.error("request error",err.message);fail(res,400,"BAD_REQUEST","Request could not be processed.");});
app.listen(PORT,"0.0.0.0",()=>console.log("Rumin Web Platform API listening on "+PORT));
