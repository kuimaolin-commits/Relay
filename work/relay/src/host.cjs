'use strict'
const http=require('http'),tls=require('https'),fs=require('fs'),path=require('path'),os=require('os'),crypto=require('crypto'),udp=require('dgram'),readline=require('readline'),spawn=require('node:child_process').spawn
const root=path.join(process.env.LOCALAPPDATA,'Relay'),legacy=path.join(root,'Inbox'),defaultDir=path.resolve(process.env.RELAY_INBOX||legacy),pref=path.join(root,'devices.json')
fs.mkdirSync(root,{recursive:true})
const key=crypto.randomBytes(32).toString('hex'),uid=crypto.randomUUID,pc='pc',users=new Map(),offers=new Map(),files=new Map(),hints=new Map()
let flash={active:false,connected:false,tag:'',status:'',help:'',ip:''}
let cfg={mode:'stars',stars:{}}
if(fs.existsSync(pref))cfg=JSON.parse(fs.readFileSync(pref,'utf8'))
function persist(){fs.writeFileSync(pref+'.new',JSON.stringify(cfg));fs.renameSync(pref+'.new',pref)}
let dir=cfg.inboxPath&&path.isAbsolute(cfg.inboxPath)?path.resolve(cfg.inboxPath):defaultDir
const roots=new Set([dir,legacy,defaultDir,...(cfg.inboxRoots||[])])
function announceFolder(event){console.log(event+' '+Buffer.from(dir).toString('base64'))}
let changing=false
async function selectFolder(line){
 if(changing||!line.startsWith('FOLDER '))return
 changing=true
 try{
  const raw=Buffer.from(line.slice(7),'base64').toString('utf8')||defaultDir
  if(!path.isAbsolute(raw))throw Error()
  const folder=path.resolve(raw)
  await fs.promises.mkdir(folder,{recursive:true})
  const test=path.join(folder,'.relay-'+uid()+'.tmp')
  const fh=await fs.promises.open(test,'wx')
  await fh.close();await fs.promises.unlink(test)
  const old=cfg
  cfg={...cfg,inboxPath:folder,locationSet:true,inboxRoots:[...new Set([...roots,folder])]}
  try{persist()}catch(e){cfg=old;throw e}
  roots.add(folder);dir=folder
  announceFolder('LOCATION')
 }catch{console.log('LOCATION_ERROR')}finally{changing=false}
}
const stamp=st=>[st.dev,st.ino,st.birthtimeMs,st.mtimeMs,st.size].join('/')
const CLIP_MAX=8*1024*1024,notes=new Map()
let inFlight=0,reserved=0
function purgeNotes(){for(const [id,m] of notes)if(Date.now()>=m.until)notes.delete(id)}
function clipMeta(){
 purgeNotes();const m=notes.values().next().value
 if(m)return {id:m.id,name:m.name,side:m.side,y:m.y,size:m.size,left:Math.max(0,m.until-Date.now())}
}
async function receiveClip(s,o){
 purgeNotes()
 if(inFlight+notes.size>=8||[...notes.values()].reduce((n,m)=>n+m.size,reserved+o.size)>2*CLIP_MAX)throw Error('临时收件已满')
 inFlight++;reserved+=o.size
 try{
  const bytes=Buffer.allocUnsafe(o.size)
  for(let i=0;i<o.size;){
   const part=await unpack(s,Math.min(65536,o.size-i))
   if(!part.length||part.length>o.size-i)throw Error()
   part.copy(bytes,i);i+=part.length
  }
  const text=new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(bytes)
  const {id,size,name,y,side}=o
  notes.set(id,{id,size,name,side,y,text,until:Date.now()+300000})
  setTimeout(()=>notes.delete(id),300000).unref()
  marker(side,y,'pick');console.log('CLIP')
 }finally{reserved-=o.size;inFlight--}
}
const clean=s=>String(s||'file').replace(/[\x00-\x1f\\/:*?"<>|\u202a-\u202e\u2066-\u2069]/g,'_').replace(/^[. ]+|[. ]+$/g,'').slice(0,140)||'file'
let total=0
const marker=(side,y,kind,n=0)=>console.log(['EDGE',side<0?'R':'L',Math.round(y*100),kind,n].join(' '))
function prune(){let now=Date.now();for(let [id,o] of offers)if(now-o.time>120000)offers.delete(id)
for(let [id,f] of files)if(f.to!==pc&&now-f.ts>1200000){files.delete(id);total-=f.size}
for(let [id,u] of users)if(now-u.last>150000)users.delete(id)}
setInterval(prune,10000).unref()
function peerList(){let active=[...users.keys()],all=[...new Set([...active,...Object.keys(cfg.stars)])]
return all.map(id=>({id,name:users.get(id)?.name||cfg.stars[id],online:Date.now()-users.get(id)?.last<15500,star:!!cfg.stars[id]}))}
function safeName(name){return (/^(con|prn|aux|nul|com\d|lpt\d)(\.|$)/i.test(name)?'_':'')+name}
const recent=new Map()
async function recentLocal(){
 const files=[]
 for(const folder of ['Downloads','Music','Pictures','Documents','Videos','Desktop']){
 const base=path.join(os.homedir(),folder)
 try{const entries=await fs.promises.readdir(base,{withFileTypes:true})
 for(const entry of entries){
 if(!entry.isFile()||entry.name.startsWith('.')||/\.(ini|lnk|url|tmp|crdownload|part|sys|dat)$/i.test(entry.name))continue
 const file=path.join(base,entry.name)
 const st=await fs.promises.lstat(file).catch(()=>null)
 if(st?.isFile())files.push({file,name:entry.name,ts:st.mtimeMs,size:st.size})
 }}catch{}
 }
 return files.sort((a,b)=>b.ts-a.ts).slice(0,50).map(f=>{const fileId=uid();recent.set(fileId,f);return {fileId,name:f.name,size:f.size,ts:f.ts}})
}
async function localFile(id){
 const f=recent.get(id);if(!f)throw Error('请刷新最近文件')
 const st=await fs.promises.lstat(f.file)
 if(!st.isFile()||st.mtimeMs!==f.ts||st.size!==f.size)throw Error('文件已改变，请重新添加')
 return f
}
// Only files already surfaced by this session's recent list or local inbox may be streamed.
const viewTypes={jpg:'image/jpeg',jpeg:'image/jpeg',png:'image/png',webp:'image/webp',avif:'image/avif',gif:'image/gif',bmp:'image/bmp',heic:'image/heic',heif:'image/heif',mp4:'video/mp4',m4v:'video/mp4',mov:'video/quicktime',webm:'video/webm',mkv:'video/x-matroska','3gp':'video/3gpp',avi:'video/x-msvideo',mp3:'audio/mpeg',m4a:'audio/mp4',wav:'audio/wav',ogg:'audio/ogg',flac:'audio/flac',opus:'audio/ogg',aac:'audio/aac',m4b:'audio/mp4',txt:'text/plain',log:'text/plain',md:'text/plain',csv:'text/plain',json:'text/plain'}
async function streamAsset(id,received,req,res,answer){
 const f=received?files.get(id):await localFile(id)
 if(!f)return answer({},404)
 const file=received?f.dest:f.file
 if(received&&!roots.has(path.dirname(file)))return answer({},404)
 const st=await fs.promises.lstat(file)
 const kind=Object.hasOwn(viewTypes,path.extname(f.name).slice(1).toLowerCase())?viewTypes[path.extname(f.name).slice(1).toLowerCase()]:null
 if(!kind||!st.isFile()||st.size!==f.size)return answer({},404)
 const size=st.size,range=req.headers.range
 let first=0,last=size-1
 if(range){
  const m=/^bytes=(\d*)-(\d*)$/.exec(range)
  if(!m||(!m[1]&&!m[2])){res.writeHead(416,{'Content-Range':'bytes */'+size});return res.end()}
  if(m[1]){first=Number(m[1]);if(m[2])last=Math.min(last,Number(m[2]))}
  else first=Math.max(0,size-Number(m[2]))
  if(first>last||!Number.isSafeInteger(first)||!Number.isSafeInteger(last)){res.writeHead(416,{'Content-Range':'bytes */'+size});return res.end()}
  res.setHeader('Content-Range','bytes '+first+'-'+last+'/'+size)
 }
 res.writeHead(range?206:200,{'Content-Type':kind,'Accept-Ranges':'bytes','Content-Length':last-first+1,'Content-Security-Policy':"default-src 'none'; sandbox",'Cross-Origin-Resource-Policy':'same-origin'})
 if(req.method==='HEAD'||!size)return res.end()
 const data=fs.createReadStream(file,{start:first,end:last})
 res.once('close',()=>data.destroy());data.on('error',()=>res.destroy()).pipe(res)
}
async function storeStream(s,item,o,onBytes,job){
 const dir=o.folder
 await fs.promises.mkdir(dir,{recursive:true});const temp=path.join(dir,'.'+uid()+'.part')
 const st=await fs.promises.statfs(dir)
 if(st.bavail*st.bsize<item.size)throw Error('磁盘空间不足')
 const handle=await fs.promises.open(temp,'wx')
 try{
 // Keep one bounded disk write in flight while TLS fills the next block.
 async function saveBlock(data,progress){
 let off=0;while(off<data.length){const n=await handle.write(data,off,data.length-off);if(!n.bytesWritten)throw Error('写入失败');off+=n.bytesWritten}
 o.time=Date.now();onBytes(progress)
 }
 let writing=Promise.resolve(),diskError
 try{for(let left=item.size;left;){
 const data=await unpack(s,Math.min(262144,left))
 await writing;if(diskError)throw diskError
 left-=data.length
 writing=saveBlock(data,item.size-left).catch(e=>{diskError=e})
 }
 await writing;if(diskError)throw diskError
 }finally{await writing;await handle.close()}
 if(job.stopped)throw Error('已取消接收')
 job.sealing=o.done+1===o.items.length
 const ext=path.extname(item.name),stem=path.basename(item.name,ext)
 for(let i=0;i<999;i++){
 const dest=path.join(dir,safeName(stem+(i?' ('+i+')':'')+ext))
 try{await fs.promises.link(temp,dest);return dest}catch(e){if(e.code==='EEXIST')continue
 if(!['EPERM','ENOTSUP','EXDEV','EACCES'].includes(e.code))throw e
 try{await fs.promises.copyFile(temp,dest,fs.constants.COPYFILE_EXCL);return dest}catch(err){if(err.code!=='EEXIST')throw err}}
 }
 throw Error('同名文件过多')
 }finally{await fs.promises.unlink(temp).catch(()=>{})}
}
async function pump(source,s,total,onBytes){
 let sent=0
 for await(const b of source){
 if(s.destroyed||sent+b.length>total)throw Error('传输中断')
 if(!s.write(b))await new Promise((ok,fail)=>{
 function cleanup(){s.off('close',closed);s.off('drain',done)}
 function closed(){cleanup();fail(Error('接收端断开'))}
 function done(){cleanup();ok()}
 s.once('close',closed);s.once('drain',done);if(s.destroyed)closed()
 })
 sent+=b.length;onBytes(sent)}
 if(sent!==total)throw Error('文件已改变')
}


const tls2=require('tls')
const uiPort=Number(process.env.RELAY_UI||39941),port=Number(process.env.RELAY_PORT||39942),localName=process.env.RELAY_NAME||os.hostname(),hist=path.join(root,'received.json')
const valid=s=>/^[a-f0-9]{64}$/.test(s)
const packet=o=>{let b=Buffer.from(JSON.stringify(o)),len=Buffer.alloc(4);len.writeUInt32BE(b.length);return Buffer.concat([len,b])}
function unpack(s,n){return new Promise((ok,err)=>{
 if(n===0)return ok(Buffer.alloc(0))
 function clear(){s.off('readable',read);s.off('close',end);s.off('end',end);s.off('error',end)}
 function end(){clear();err(Error('数据流中断'))}
 function read(){let b=s.read(n);if(b){clear();ok(b)}else if(s.readableEnded||s.destroyed)end()}
 s.on('readable',read);s.once('close',end);s.once('end',end);s.once('error',end);read()})}
async function header(s){let n=(await unpack(s,4)).readUInt32BE();if(n>262144||n<2)throw Error('格式错误');return JSON.parse((await unpack(s,n)).toString())}
function remoteID(s){let c=s.getPeerCertificate();if(!c?.raw)throw Error('缺少设备证书');return crypto.createHash('sha256').update(c.raw).digest('hex')}
function available(id){let p=users.get(id);return p&&Date.now()-p.last<15500?p:null}
function displayName(name){return name==='V2417A'?'iQOO Z9 Turbo+':name}
function devices(){return [...new Set([...users.keys(),...Object.keys(cfg.stars)])].map(id=>{let p=available(id);return {id,name:displayName(p?.name||cfg.stars[id]||users.get(id).name),type:p?.type||'phone',star:!!cfg.stars[id],online:!!p,flash:!!(p&&p.flash&&flash.active)}}).filter(p=>p.online||p.star)}
function serve(cert){
 const me=cert.fingerprint,opts={pfx:Buffer.from(cert.pfx,'base64'),passphrase:cert.password,minVersion:'TLSv1.2',rejectUnauthorized:false}
 const clientTLS={secureContext:tls2.createSecureContext(opts),rejectUnauthorized:false,highWaterMark:524288}
 const held=new Map()
 const jobs=new Map()
 const jobKey=(out,server,id)=>(out?'send/':'receive/')+server+'/'+id
 function register(out,server,id){
  if(!valid(server)||typeof id!=='string'||!/^[0-9a-f-]{36}$/i.test(id))throw Error('传输编号无效')
  const key=jobKey(out,server,id)
  if(jobs.has(key))throw Error('传输编号重复')
  const job={key,out,id,server,at:Date.now(),socket:null,stopped:false}
  jobs.set(key,job);return job
 }
 function task(out,server,id){
  const job=jobs.get(jobKey(out,server,id))
  if(!job||job.stopped)throw Error('已取消传输')
  job.at=Date.now();return job
 }
 function tell(m){
  const line=JSON.stringify({meter:m})+'\n'
  if(m.done||m.fail)activeMeters.delete(m.id)
  else if(!m.out)activeMeters.set(m.id,line)
  for(const r of viewers)if(!r.writableNeedDrain)r.write(line)
 }
 function cancel(out,server,id,remote){
  if(typeof out!=='boolean'||!valid(server)||typeof id!=='string')return false
  const job=jobs.get(jobKey(out,server,id))
  if(!job||job.sealing)return false
  if(job.stopped)return true
  job.stopped=true;job.at=Date.now()
  if(!out){const o=offers.get(id);if(o&&o.from===server)o.state='cancelled'}
  tell({out,server,id,fail:true,cancelled:true,remote})
  if(!remote)rpc(server,{action:'cancel',out:!out,id}).catch(()=>{})
  job.socket?.destroy()
  if(out){const lease=held.get(server+'/'+id);if(lease){held.delete(server+'/'+id);clearTimeout(lease.expiry);lease.destroy()}}
  return true
 }
 setInterval(()=>{for(const [key,j] of jobs)if(!j.socket&&Date.now()-j.at>(j.stopped?30000:125000))jobs.delete(key)},15000).unref()

 function retain(k,s){
 const timer=setTimeout(()=>{if(held.get(k)===s){held.delete(k);s.destroy()}},5000)
 timer.unref();s.expiry=timer;held.set(k,s)
 }
 io.on('line',selectFolder);announceFolder('CURRENT')
 let revision=0
 if(fs.existsSync(hist))for(const f of JSON.parse(fs.readFileSync(hist,'utf8'))){
  const folder=f.folder||(f.relayDir?defaultDir:legacy)
  if(!roots.has(folder)||!f.disk||path.basename(f.disk)!==f.disk||f.disk==='..'||f.disk==='.')continue
  const dest=path.join(folder,f.disk)
  if(path.dirname(dest)!==folder)continue
  files.set(f.id,{...f,folder,dest});revision++
 }
 let lans=[]
 const listeners=new Map()
 const addresses=()=>Object.values(os.networkInterfaces()).flat().filter(i=>i.family==='IPv4'&&!i.internal&&/^(10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)/.test(i.address))

 const num=x=>x.split('.').reduce((n,i)=>n*256+(+i),0),same=x=>lans.some(net=>((num(x)^num(net.address))&num(net.netmask))===0)
 const same24=(a,b)=>!!a&&!!b&&a.split('.').slice(0,3).join('.')===b.split('.').slice(0,3).join('.')
 const group='239.193.84.33',udpPort=39946,d=udp.createSocket({type:'udp4',reuseAddr:true})
 const helloFrame=()=>{const o={relay:3,id:me,name:localName,type:'pc',port};if(flash.active&&flash.tag)o.flash=flash.tag;return Buffer.from(JSON.stringify(o))}
 const pingFrame=()=>{const o={relay:3,id:me,name:localName,type:'pc',port,refresh:true};if(flash.active&&flash.tag)o.flash=flash.tag;return Buffer.from(JSON.stringify(o))}
 let flashChild=null
 const flashState=()=>({active:flash.active,connected:flash.active&&[...users.values()].some(u=>u.flash&&Date.now()-u.last<15500),frequency:0,busy:false,joining:false,help:flash.help||'',status:flash.status||'',devices:[],tag:flash.tag||'',ap:true})
 function startFlashGo(){
  const script=path.join(__dirname,'flash-go.ps1')
  if(!fs.existsSync(script)){flash.help='flash';flash.status='缺少电脑闪连组件 flash-go.ps1';flash.active=false;flash.tag='';return}
  let child
  try{child=spawn('powershell.exe',['-NoProfile','-NonInteractive','-ExecutionPolicy','Bypass','-File',script,'-Ssid','Relay-'+flash.tag,'-Passphrase',flash.tag],{windowsHide:true,stdio:['pipe','pipe','pipe']})}
  catch{flash.help='flash';flash.status='电脑闪连未能启动，请重试';flash.active=false;flash.tag='';return}
  flashChild=child
  const out=readline.createInterface({input:child.stdout})
  out.on('line',line=>{if(flashChild!==child)return;const m=/^GOIP\s+(\d+\.\d+\.\d+\.\d+)/.exec(line);if(m){flash.ip=m[1];flash.status='电脑闪连已开启，等待对方加入…';sendHello(true)}})
  child.stderr.on('data',d=>{if(flashChild===child){const t=String(d).trim();if(t)console.error('Flash '+t)}})
  const fail=msg=>{if(flashChild!==child)return;flashChild=null;if(flash.active){flash.active=false;flash.help='flash';flash.status=msg;flash.tag='';flash.ip=''}}
  child.on('error',()=>fail('电脑闪连未能启动，请重试'))
  child.on('exit',()=>fail('电脑闪连已停止，请重试'))
 }
 function stopFlashGo(){
  const child=flashChild;flashChild=null
  if(child){try{child.stdin.write('stop\n')}catch{};try{child.kill()}catch{}}
 }
 async function flashAction(action){
  action=String(action||'').toLowerCase()
  if(action==='open'||action==='retry'){
   if(flash.active&&flashChild)return
   stopFlashGo();flash.tag=crypto.randomBytes(8).toString('hex');flash.ip='';flash.help='';flash.status='正在启动电脑闪连…';flash.active=true;startFlashGo();return
  }
  if(action==='leave'||action==='disconnect'){
   stopFlashGo();flash.active=false;flash.connected=false;flash.tag='';flash.ip='';flash.help='';flash.status=''
   for(const [id,u] of users)if(u.flash)users.delete(id)
   updateLAN()
  }
 }
 // Serialize history commits. Windows scanners can briefly hold the old file open.
 let historyJob=Promise.resolve()
 async function commit(){
 const data=JSON.stringify([...files.values()].slice(-200).map(({dest,...m})=>m))
 await fs.promises.writeFile(hist+'.new',data)
 for(let i=0;;i++){
 try{await fs.promises.rename(hist+'.new',hist);return}
 catch(e){if(i===5||!['EPERM','EBUSY','EACCES'].includes(e.code))throw e
 await new Promise(ok=>setTimeout(ok,12*(1<<i)))}
 }
 }
 async function eraseReceipt(a){
  const ids=new Set(Array.isArray(a.ids)?a.ids:[a.id]),removed=[],failed=[]
  let missing=0
  if(!ids.size||ids.size>500||[...ids].some(id=>typeof id!=='string'))throw Error('无效选择')
  for(const id of ids){
   const f=files.get(id)
   if(!f){failed.push(id);continue}
   if(a.file===true){
    if(!roots.has(f.folder)||path.dirname(f.dest)!==f.folder||path.basename(f.dest)!==f.disk){failed.push(id);continue}
    try{
     const st=await fs.promises.lstat(f.dest)
     if(!st.isFile()||st.size!==f.size||(f.stamp?stamp(st)!==f.stamp:Math.abs(st.mtimeMs-f.ts)>5000)){
      failed.push(id);continue
     }
     await fs.promises.unlink(f.dest)
    }catch(e){
     if(e.code!=='ENOENT'||!fs.existsSync(f.folder)){failed.push(id);continue}
     missing++
    }
   }
   files.delete(id);removed.push(id);revision++
  }
  if(removed.length){historyJob=historyJob.then(commit,commit);await historyJob}
  return {failed,removed,missing}
 }
 function updateLAN(){
 let next
 try{next=addresses()}catch{return}
 const current=new Set(next.map(net=>net.address))
 for(const [ip,server] of listeners)if(!current.has(ip)){
 listeners.delete(ip);try{server.close()}catch{}
 try{d.dropMembership(group,ip)}catch{}
 }
 lans=next
 for(const net of lans)if(!listeners.has(net.address)){
 try{d.addMembership(group,net.address)}catch{}
 listenLAN(net)
 }
 for(const [id,u] of users)if(!same(u.ip))users.delete(id)
 }
 function sendHello(refresh=false){
 updateLAN()
 const frame=refresh?pingFrame():helloFrame()
 const now=Date.now()
 for(const u of users.values())if(same(u.ip)&&now-u.last<60000&&(refresh||now-(u.direct||0)>3500)){u.direct=now;d.send(frame,udpPort,u.ip,()=>{})}
 for(const net of lans){
 const bc=net.address.split('.').map((a,i)=>Number(a)|(255-Number(net.netmask.split('.')[i]))).join('.')
 d.send(frame,udpPort,bc,()=>{})
 try{d.setMulticastInterface(net.address);d.send(frame,udpPort,group,()=>{})}catch{}
 }}
 d.on('message',(m,a)=>{if(m.length>512||!same(a.address))return
 try{let p=JSON.parse(m.toString());if(p.relay!==3||p.id===me||!valid(p.id)||p.port<39942||p.port>39945||!Number.isInteger(p.port))return
 if(users.size>64&&!users.has(p.id))return
 const prev=users.get(p.id),now=Date.now()
 const respond=!prev||prev.ip!==a.address||now-prev.last>12000||p.refresh===true&&now-(prev.reply||0)>750
 if(respond)d.send(helloFrame(),udpPort,a.address,()=>{})
 const onFlash=!!(flash.active&&flash.ip&&same24(flash.ip,a.address)&&/^[a-f0-9]{16}$/.test(p.flash||''))
 users.set(p.id,{ip:a.address,port:p.port,name:displayName(clean(p.name).slice(0,32)),type:p.type==='pc'?'pc':'phone',last:now,direct:prev?.direct||0,reply:respond?now:prev.reply,flash:onFlash})
 }catch{}})
 d.on('error',e=>console.error('Discovery '+e.code))
 d.bind(udpPort,()=>{d.setBroadcast(true);d.setMulticastTTL(1);sendHello();setInterval(sendHello,2300)})
 const checking=new Map()
 function confirmPeer(id,p){
 const now=Date.now()
 if(!cfg.stars[id]||now-p.last<12000||now-p.last>150000||now-(checking.get(id)||0)<8500||!same(p.ip))return
 checking.set(id,now)
 const s=tls2.connect({...clientTLS,host:p.ip,port:p.port})
 s.on('error',()=>s.destroy())
 const timer=setTimeout(()=>s.destroy(),3500);s.once('close',()=>clearTimeout(timer))
 s.once('secureConnect',async()=>{
 try{
 if(remoteID(s)!==id)return
 s.write(packet({action:'alive'}))
 if((await header(s)).alive===true&&users.get(id)===p)p.last=Date.now()
 }catch{}finally{s.destroy()}
 })
 }
 setInterval(()=>{for(const [id,p] of users)confirmPeer(id,p)},2300).unref()
 const guard=s=>{s.setTimeout(60000,()=>s.destroy());s.on('error',()=>{});s.setNoDelay(true)}
 async function rpc(id,a,body){
 let p=available(id);if(!p)throw Error('设备已离线')
 const job=a.action==='put'?task(true,id,a.id):null
 const key=id+'/'+a.id
 let s=body&&held.get(key),kept=false
 if(s){held.delete(key);clearTimeout(s.expiry);if(s.destroyed||s.readableEnded)s=null}
 try{
 if(!s){
 s=tls2.connect({...clientTLS,host:p.ip,port:p.port});guard(s)
 await new Promise((ok,err)=>{s.once('secureConnect',ok);s.once('error',err);s.once('close',()=>err(Error('连接中断')))})
 // Discovery is untrusted. The peer must prove possession of this exact certificate before we send anything.
 if(remoteID(s)!==id)throw Error('设备标识不一致')
 }
 if(job){if(job.stopped)throw Error('已取消发送');job.socket=s}
 s.write(packet({...a,chain:a.action==='offer'||!!a.more,name:localName}));if(body)await pump(body,s,a.size,a.action==='clipPut'?()=>{}:watch({out:true,id:a.id,server:id,i:a.i+1}))
 const result=await header(s)
 if(job?.stopped)throw Error('已取消发送')
 if(a.action==='offer'&&result.id)register(true,id,result.id)
 if(job&&(!a.more||!result.ok))jobs.delete(job.key)
 if(a.action==='wait'&&!['ok','pending'].includes(result.state))jobs.delete(jobKey(true,id,a.id))
 if(result.chain===true&&held.size<8&&((a.action==='offer'&&result.state==='ok'&&typeof result.id==='string')||(body&&result.ok&&a.more))){
 retain(id+'/'+(body?a.id:result.id),s);kept=true
 }
 return result
 }finally{if(job){job.socket=null;job.at=Date.now()}if(!kept)s?.destroy()}}
 let lastEdge=0
 const viewers=new Set(),activeMeters=new Map()
 function watch(meta){
 let stamp=0
 const tick=(bytes,done=false,fail=false)=>{
 const t=Date.now();if(bytes&&!done&&!fail&&t-stamp<145)return
 stamp=t;const current=users.get(meta.server);if(current)current.last=t
 const job=jobs.get(jobKey(meta.out,meta.server,meta.id))
 if(!job?.stopped)tell({...meta,clock:t,bytes:bytes+(meta.offset||0),done,fail})
 }
 tick(0);return tick
 }
 let channel,owner='',lastPulse=0,lastSelect=0
 async function sendMotion(id,a){
 const p=available(id);if(!p)throw Error('设备已离线')
 if(channel&&(channel.peer!==id||channel.destroyed||Date.now()-channel.latest>1100)){channel.destroy();channel=null}
 if(!channel){
 if(a.end)return
 const s=tls2.connect({...clientTLS,host:p.ip,port:p.port})
 guard(s);s.setTimeout(1900)
 try{await new Promise((ok,err)=>{s.once('secureConnect',ok);s.once('error',err);s.once('close',()=>err(Error('连接中断')))})
 if(remoteID(s)!==id)throw Error('设备标识不一致')
 }catch(e){s.destroy();throw e}
 s.peer=id;channel=s
 }
 const frame=packet({action:'motion',a:a.a,side:a.side,y:a.y,select:!!a.select,end:!!a.end,cut:a.cut,tilt:a.tilt,card:a.card})
 channel.latest=Date.now()
 if(a.end||a.select){channel.end(frame);channel=null}else channel.write(frame)
 }
 function showMotion(id,m){
 const t=Date.now()
 const sender=users.get(id);if(!sender)return;sender.last=t
 const a=m.end?0:Math.min(1,Math.max(0,Number(m.a)||0)),side=m.side===1?-1:1,y=Math.min(1,Math.max(0,+m.y||.5))
 if(m.select){
 if(t-lastSelect>=650){lastSelect=t;marker(side,.5,'pick')
 for(const r of viewers)if(!r.writableNeedDrain)r.write(JSON.stringify({select:true,side,y:.5})+'\n')}
 return}
 if(owner!==id&&(!a||t-lastPulse<480)||a&&t-lastPulse<15&&!m.card)return
 let card
 if(a&&m.card){
 const ext=typeof m.card.ext==='string'&&/^[A-Z0-9]{1,5}$/.test(m.card.ext)?m.card.ext:'FILE'
 const pixels=typeof m.card.pixels==='string'&&/^[a-zA-Z0-9+/]{12800}$/.test(m.card.pixels)?m.card.pixels:''
 const layers=Array.isArray(m.card.layers)?m.card.layers.slice(0,2).map(p=>typeof p==='string'&&/^[A-Za-z0-9+/]{2048}$/.test(p)?p:''):[]
 card={layers,count:Math.max(1,Math.min(256,m.card.count|0)),ext,pixels}
 console.log('CARD '+card.count+' '+ext+' '+(pixels||'-')+' '+(layers[0]||'-')+' '+(layers[1]||'-'))
 }
 owner=a?id:'';lastPulse=a?t:0
 const cut=Number.isFinite(m.cut)?Math.max(-1,Math.min(1.2,m.cut)):-1,tilt=Math.max(-10,Math.min(10,+m.tilt||0))
 const line=JSON.stringify({a,side,y,card,cut,tilt})+'\n'
 for(const r of viewers)if(!r.writableNeedDrain)r.write(line)
 console.log(['EDGE',side<0?'R':'L',Math.round(y*100),'hint',Math.round(a*1000),Math.round(cut*1000),Math.round(tilt*100)].join(' '))
 }
 function listenLAN(net){const server=tls2.createServer({...opts,highWaterMark:524288,requestCert:true,handshakeTimeout:5000},async s=>{
 guard(s)
 try{if(!same(s.remoteAddress))throw Error('非本地')
 const id=remoteID(s)
 // A verified inbound connection is stronger presence evidence than a missed beacon.
 const known=users.get(id)
 if(known||cfg.stars[id])users.set(id,{...known,ip:s.remoteAddress,last:Date.now(),port:known?.port||39942,name:known?.name||displayName(cfg.stars[id]),type:known?.type||'phone'})
 let batch=''
 for(;;){
 const msg=await header(s)
 if(batch&&(msg.action!=='put'||msg.id!==batch))throw Error('批次不一致')
 s.setTimeout(60000)
 let a=msg,o=offers.get(a.id),now=Date.now(),side=a.side===1?-1:1,y=Math.max(.08,Math.min(.92,Number(a.y)||.5)),auto=cfg.mode==='all'||cfg.mode==='stars'&&cfg.stars[id]
 let reply=v=>s.end(packet(v))
 if(a.action==='cancel')return reply({ok:cancel(a.out,id,a.id,true)})
 if(a.action==='alive'){
 const u=users.get(id)||{ip:s.remoteAddress,port:39942,name:displayName(cfg.stars[id]),type:'phone',last:Date.now()}
 u.last=Date.now()
 if(flash.active&&flash.ip&&same24(flash.ip,s.remoteAddress)&&/^[a-f0-9]{16}$/.test(a.flash||'')){u.flash=true;u.direct=Date.now();u.ip=s.remoteAddress;u.name=displayName(clean(a.name||u.name||'Relay'));users.set(id,u)}
 const alive={alive:true}
 if(flash.active&&flash.ip&&same24(flash.ip,s.remoteAddress)){alive.flash=flash.tag;alive.name=localName;alive.type='pc'}
 return reply(alive)
 }
 if(a.action==='motion'){
 s.setTimeout(1500);let n=0
 while(a.action==='motion'&&Date.now()-now<90000){
 if(++n>60+(Date.now()-now)/13)break
 showMotion(id,a);if(a.end)break;a=await header(s)
 }
 return s.end()}
 if(a.action==='clipOffer'){
  if(!Number.isSafeInteger(a.size)||a.size<1||a.size>CLIP_MAX)return reply({error:'文字长度超出限制'})
  if(offers.size>=64||[...offers.values()].some(x=>x.from===id&&x.state==='pending'))return reply({error:'还有待确认的请求'})
  const x={id:uid(),from:id,name:displayName(clean(a.name).slice(0,32)),clip:true,size:a.size,side,y,state:auto?'ok':'pending',time:now}
  offers.set(x.id,x)
  if(!auto&&now-lastEdge>2400){console.log('CLIP');lastEdge=now}
  return reply({id:x.id,state:x.state})
 }
 if(a.action==='offer'){
 let items=a.items;if(!Array.isArray(items)||!items.length||items.length>256||items.some(f=>!Number.isSafeInteger(f.size)||f.size<0))throw Error('文件信息无效')
 if(offers.size>64||[...offers.values()].some(x=>x.from===id&&x.state==='pending'))return reply({error:'还有待确认的请求'})
 let x={id:uid(),from:id,name:displayName(clean(a.name).slice(0,32)),side,y,folder:dir,items:items.map(f=>({name:clean(f.name),size:f.size})),state:auto?'ok':'pending',time:now,done:0}
 register(false,id,x.id);offers.set(x.id,x);if(auto||now-lastEdge>2400){marker(side,y,auto?'start':'request',items.length);lastEdge=now}
 if(a.chain===true&&auto){batch=x.id;s.setTimeout(9000);s.write(packet({id:x.id,state:x.state,chain:true}));continue}
 return reply({id:x.id,state:x.state})}
 if(!o||o.from!==id)return reply({error:'请求已过期'})
 if(a.action==='wait')return reply({state:o.state})
 if(o.clip){
  if(a.action!=='clipPut'||o.state!=='ok'||a.size!==o.size)throw Error()
  o.state='used';await receiveClip(s,o);return reply({ok:true})
 }
 if(a.action!=='put'||o.state!=='ok'||!Number.isInteger(a.i))throw Error('接收尚未确认')
 let item=o.items[a.i];if(!item||item.lock||a.size!==item.size)throw Error('超出接收限制')
 item.lock=true
 const job=task(false,id,o.id);job.socket=s
 const track=watch({out:false,server:id,id:o.id,i:a.i+1,n:o.items.length,total:o.items.reduce((n,f)=>n+f.size,0),offset:o.loaded||0})
 let dest;try{dest=await storeStream(s,item,o,n=>track(n),job)}catch(e){track(0,false,true);if(!job.stopped)jobs.delete(job.key);throw e}
 finally{job.socket=null;job.at=Date.now()}
 o.loaded=(o.loaded||0)+item.size
 let f={relayDir:true,folder:o.folder,stamp:stamp(await fs.promises.lstat(dest)),name:item.name,disk:path.basename(dest),dest,id:uid(),side:o.side,y:o.y,ts:Date.now(),from:o.name,batch:o.id,size:item.size,to:pc}
 files.set(f.id,f);revision++;o.time=Date.now();o.done++
 historyJob=historyJob.then(commit,commit)
 await historyJob
 track(item.size,o.done===o.items.length)
 if(o.done===o.items.length){jobs.delete(job.key);o.state='done';marker(o.side,o.y,'received',o.done)}
 if(a.chain===true&&o.done<o.items.length){batch=o.id;s.setTimeout(9000);s.write(packet({ok:true,chain:true}));continue}
 return reply({ok:true})
 }
 }catch(e){if(!s.destroyed)s.end(packet({error:'传输中断或超过接收限制'}))}})
 listeners.set(net.address,server)
 server.maxConnections=32;server.on('error',e=>{
 if(listeners.get(net.address)===server)listeners.delete(net.address)
 console.error('Relay interface '+e.code)
 });server.listen(port,net.address)}
 let styleStamp=fs.statSync('Relay.html').mtimeMs
 fs.watchFile('Relay.html',{interval:900,persistent:false},st=>{if(st.size>0)styleStamp=st.mtimeMs})
 const ui=http.createServer({highWaterMark:262144},async(req,res)=>{
 res.setHeader('Cache-Control','no-store');res.setHeader('Referrer-Policy','no-referrer');res.setHeader('X-Content-Type-Options','nosniff');res.setHeader('X-Frame-Options','DENY')
 function answer(v,code=200){res.writeHead(code,{'Content-Type':'application/json'});res.end(JSON.stringify(v))}
 try{
 let host='127.0.0.1:'+uiPort
 if(req.headers.host!==host||req.headers.origin&&req.headers.origin!=='http://'+host)return answer({},403)
 if(req.url==='/'){res.writeHead(200,{'Content-Type':'text/html; charset=utf-8'});return res.end(fs.readFileSync('Relay.html'))}
 if(req.method==='GET'&&/^\/materials\/(720|1080|1220|1440)-(?:contact[01]|bloom|lens)\.png$/.test(req.url)){
  const png=await fs.promises.readFile(path.join(__dirname,req.url.slice(1)))
  res.writeHead(200,{'Content-Type':'image/png','Content-Length':png.length,'Cross-Origin-Resource-Policy':'same-origin'})
  return res.end(png)
 }
 if(req.headers.authorization!=='Bearer '+key)return answer({},401)
 let u=new URL(req.url,'http://localhost'),p=u.pathname.slice(1),q=u.searchParams,id=q.get('id')
 if(p==='asset'&&['GET','HEAD'].includes(req.method))return await streamAsset(id,q.get('box')==='1',req,res,answer)
 if(p==='get'){let f=files.get(id);if(!f||fs.lstatSync(f.dest).isSymbolicLink())return answer({},404)
 res.writeHead(200,{'Content-Type':'application/octet-stream','Content-Disposition':'attachment','Content-Length':f.size});return fs.createReadStream(f.dest).on('error',()=>res.destroy()).pipe(res)}
 if(p==='motion'&&req.method==='GET'){
 res.writeHead(200,{'Content-Type':'application/x-ndjson'});res.write('\n');for(const m of activeMeters.values())res.write(m)
 viewers.add(res);res.on('close',()=>viewers.delete(res));return}
 if(req.method!=='POST')return answer({},405)
 if(p==='recent'){if(recent.size>500)recent.clear();return answer({items:await recentLocal()})}
 if(p==='thumb')return await streamAsset(id,false,req,res,answer)
 if(p==='locate'){const recentFile=await localFile(id)
 const proc=require('node:child_process').spawn(path.join(process.env.SystemRoot,'explorer.exe'),['/select,',recentFile.file],{windowsHide:false,stdio:'ignore'})
 await new Promise((resolve,reject)=>{proc.once('spawn',resolve);proc.once('error',reject)})
 return answer({})}
 if(p==='clipPut'){
  const size=Number(req.headers['content-length'])
  if(!id||!Number.isSafeInteger(size)||size<=0||size>CLIP_MAX)throw Error('文字长度超出限制')
  const out=await rpc(q.get('server'),{id,size,action:p},req)
  return answer(out,out.error?409:200)
 }
 if(p==='put'){
 const f=q.has('local')?await localFile(q.get('local')):null
 const size=f?f.size:Number(req.headers['content-length'])
 if(!Number.isSafeInteger(size)||size<0)throw Error('文件长度无效')
 const source=f?fs.createReadStream(f.file,{highWaterMark:262144}):req
 source.on('error',()=>{})
 try{let out=await rpc(q.get('server'),{id,i:Number(q.get('i')),size,action:p,more:q.get('more')==='1'},source)
 return answer(out,out.error?409:200)}finally{if(f)source.destroy()}
 }
 let chunks=[],n=0;for await(let part of req){n+=part.length;if(n>262144)return answer({},413);chunks.push(part)}
 let body=Buffer.concat(chunks),a=p==='put'?{}:JSON.parse(body.toString()||'{}')
 if(p==='cancel')return answer({ok:cancel(a.out,a.server,a.id,false)})
 if(p==='clipRead'){
  purgeNotes();const m=notes.get(a.id),off=a.offset||0
  if(!m||!Number.isInteger(off)||off<0||off>m.text.length)throw Error('临时文字已过期')
  let end=Math.min(off+32768,m.text.length)
  if(end<m.text.length&&/[\uD800-\uDBFF]/.test(m.text[end-1]))end--
  return answer({text:m.text.slice(off,end),more:end<m.text.length})
 }
 if(p==='clipDrop'){notes.delete(a.id);return answer({})}
 if(p==='eraseReceipt')return answer(await eraseReceipt(a))
 if(p==='reveal'){
 const file=files.get(a.id)
 if(!file||typeof file.disk!=='string'||path.basename(file.disk)!==file.disk||!roots.has(path.dirname(file.dest)))return answer({error:'找不到文件'},404)
 const args=fs.existsSync(file.dest)?['/select,',file.dest]:[file.folder]
 const proc=require('node:child_process').spawn(path.join(process.env.SystemRoot,'explorer.exe'),args,{windowsHide:false,stdio:'ignore'})
 await new Promise((resolve,reject)=>{proc.once('spawn',resolve);proc.once('error',reject)})
 return answer({})
 }
 if(p==='refresh'){sendHello(true);return answer({lan:lans.length>0})}
 if(p==='flash'){await flashAction(a.action);return answer(flashState())}
 if(p==='state')return answer({styleStamp,self:me,peers:devices(),mode:cfg.mode,flash:flashState(),place:{path:dir,defaultPath:defaultDir,ready:!!cfg.locationSet},clip:clipMeta(),cursor:revision,files:a.cursor===revision?[]:[...files.values()].slice(-200).map(({dest,folder,stamp,...m})=>m),pending:[...offers.values()].filter(o=>o.state==='pending').map(({folder,...m})=>m)})
 if(p==='hint'){await sendMotion(a.server,a);return answer({})}
 if(p==='mode'&&['stars','ask','all'].includes(a.mode)){cfg.mode=a.mode;persist();return answer({})}
 if(p==='star'&&valid(a.id)){if(a.on){const u=available(a.id);if(!u)return answer({error:'设备已离线，暂不能添加星标'},409);cfg.stars[a.id]=u.name}else delete cfg.stars[a.id];persist();return answer({})}
 if(p==='decide'){let o=offers.get(id);if(!o||o.state!=='pending')throw Error('请求过期');o.state=a.ok?'ok':'no';o.time=Date.now();if(!a.ok)jobs.delete(jobKey(false,o.from,id));return answer({})}
 if(!['put','offer','clipOffer','wait','hint'].includes(p))return answer({},404)
 let target=p==='put'?q.get('server'):a.server
 let msg=p==='put'?{id,i:Number(q.get('i')),size:n}:a
 let out=await rpc(target,{...msg,action:p},p==='put'?body:null)
 answer(out,out.error?409:200)
 }catch(e){answer({error:e.message},400)}})
 ui.requestTimeout=0;ui.listen(uiPort,'127.0.0.1',()=>{let url='http://127.0.0.1:'+uiPort+'/#'+key
 if(!process.env.RELAY_UI)fs.writeFileSync('Windows.html','<!doctype html><meta charset=utf-8><title>Relay</title><script>location.replace('+JSON.stringify(url)+')</script>')
 console.log('READY '+url)})
}
const io=readline.createInterface({input:process.stdin});io.once('line',s=>serve(JSON.parse(s)));io.on('close',()=>process.exit())


