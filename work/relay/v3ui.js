const extOf=f=>(f?.name?.match(/\.([A-Za-z0-9]{1,6})$/)?.[1]||'FILE').toUpperCase()
const badges=new Map()
function iconTile(ext){
 const night=document.documentElement.dataset.skin==='dark',key=(night?'D':'L')+ext
 if(badges.has(key))return badges.get(key)
 const audio=/^(WAV|MP3|OGG|M4A|OPUS|APE|FLAC|AAC|ALAC|WMA)$/.test(ext)
 const video=/^(MP4|MOV|AVI|WEBM|MKV|M4V|WMV)$/.test(ext)
 const zip=/^(ZIP|RAR|7Z|GZ|TAR|XZ|BZ2)$/.test(ext)
 const palette=audio?['#fe769d','#ce2352']:video?['#ae88fe','#6848df']:zip?['#fbb746','#cc710d']:ext==='PDF'?['#ff7668','#d92f38']:/^(CSV|XLSX?|APK|APKS)$/.test(ext)?['#36c6a7','#00806f']:['#4fa8ff','#245ede']
 const tile=document.createElement('canvas');tile.width=320;tile.height=240
 const c=tile.getContext('2d')
 c.fillStyle=night?'#25282f':'#f8faff';c.fillRect(0,0,320,240)
 const tint=c.createLinearGradient(10,0,310,240)
 tint.addColorStop(0,palette[0]+(night?'0c':'0a'));tint.addColorStop(1,palette[0]+(night?'32':'2b'))
 c.fillStyle=tint;c.fillRect(0,0,320,240)
 const ink=c.createLinearGradient(127,48,195,184)
 ink.addColorStop(0,palette[0]);ink.addColorStop(1,palette[1])
 c.fillStyle=ink;c.shadowColor=palette[1]+'33';c.shadowOffsetY=9;c.shadowBlur=15
 c.beginPath();c.moveTo(128,44);c.lineTo(177,44);c.lineTo(210,77);c.lineTo(210,154)
 c.quadraticCurveTo(210,170,194,170);c.lineTo(126,170);c.quadraticCurveTo(110,170,110,154)
 c.lineTo(110,62);c.quadraticCurveTo(110,44,128,44);c.closePath();c.fill()
 c.shadowColor='transparent';c.fillStyle='#ffffff99';c.beginPath();c.moveTo(177,44);c.lineTo(177,65);c.quadraticCurveTo(177,77,189,77);c.lineTo(210,77);c.fill()
 c.strokeStyle='#fff';c.fillStyle='#fff';c.lineCap='round';c.lineJoin='round';c.lineWidth=6
 if(audio){
  ;[16,32,49,24,39,19,10].forEach((h,i)=>{c.beginPath();c.moveTo(130+10*i,117-h/2);c.lineTo(130+10*i,117+h/2);c.stroke()})
 }else if(video){
  c.beginPath();c.moveTo(147,95);c.lineTo(181,117);c.lineTo(147,139);c.fill()
 }else if(zip){
  for(let i=0;i<7;i++)c.fillRect(151+9*(i%2),44+10*i,9,9)
  c.strokeRect(152,120,16,19)
 }else{
  for(const [y,w] of [[96,40],[115,51],[134,30]]){c.beginPath();c.moveTo(134,y);c.lineTo(134+w,y);c.stroke()}
 }
 c.fillStyle=night?'#e4e8f4':'#485774';c.textAlign='center';c.font='600 25px "Segoe UI",sans-serif';c.fillText(ext,160,211)
 const url=tile.toDataURL('image/png')
 if(badges.size>=48)badges.delete(badges.keys().next().value)
 badges.set(key,url);return url
}
// One physical display policy for tabs, glints, drag layers and the native overlay.
function materialDpr(){
 const short=Math.max(1,Math.min(innerWidth,innerHeight))
 return Math.min(devicePixelRatio||1,1440/short)
}
function materialWidth(width){return Math.min(1440,Math.max(1,Math.ceil(width*materialDpr())))}
let lastFrames=0,displayInfo={rates:[],hz:0,chosen:0,edge:0},rateDelay=0
function refreshScreen(){
 if(typeof RelayNative!=='undefined'&&RelayNative.screenInfo)try{
  const info=JSON.parse(RelayNative.screenInfo())
  if(Array.isArray(info.rates)){
   displayInfo=info
   fps=info.rates.includes(info.chosen)?info.chosen:0
  }
 }catch{}
 reportFrames(lastFrames,displayInfo.hz)
}
function measureMotion(ms){
 if(!document.hidden&&!limitMotion&&typeof RelayNative!=='undefined'&&RelayNative.measureFrames)RelayNative.measureFrames(ms)
}
function reportFrames(value,hz){
 if(value>=1&&value<300)lastFrames=value
 if(hz>0)displayInfo.hz=hz
 const text=$('frameReading');if(!text)return
 const line=[]
 if(displayInfo.hz)line.push('系统 '+displayInfo.hz+' Hz')
 if(lastFrames)line.push('最近动效约 '+lastFrames+' 帧/秒')
 if(line.length===0)line.push('跟随系统和显示器刷新率')
 text.textContent=line.join('  ·  ')+(fps&&displayInfo.hz&&displayInfo.hz<fps-1?'，当前低于所选档位。':'')
}
function ratesPanel(box){
 refreshScreen()
 if(!native){
  const info=node('div','',box);info.className='autoRate'
  node('strong','动效帧率',info);node('span','跟随显示器刷新率',info);return
 }
 node('h3','动效帧率',box)
 const row=node('div','',box);row.className='rates frameRates'
 const options=[0,...displayInfo.rates.filter(hz=>hz>=60&&hz<=240)]
 for(const rate of options){
  const btn=node('button',rate?rate+' Hz':'自动',row)
  btn.classList.toggle('sel',rate===fps);btn.setAttribute('aria-pressed',String(rate===fps))
  btn.onclick=()=>{
   if(!native)return
   fps=rate;lastFrames=0;RelayNative.refreshRate(rate)
   row.querySelectorAll('button').forEach(b=>{b.classList.toggle('sel',b===btn);b.setAttribute('aria-pressed',String(b===btn))})
   clearTimeout(rateDelay)
   rateDelay=setTimeout(()=>{
    if(!$('modal').open||closingPanel||!btn.isConnected)return
    refreshScreen()
    if(!limitMotion){
     measureMotion(500)
     btn.animate([{transform:'scale(1)'},{transform:'scale(.93)',offset:.25},{transform:'scale(1.03)',offset:.64},{transform:'scale(1)'}],{duration:500,easing:'ease-out'})
    }
   },200)
  }
 }
 const p=node('p','',box);p.id='frameReading';reportFrames(lastFrames,displayInfo.hz)
}
const pageItems=[[],[]]
function scrollPort(){return $(mode?'inList':'feed')}
function pageFeed(){return $(mode?'inFeed':'feed')}
function gear(){return $(mode?'inSettings':'settings')}
let movingPage=false,pageSeq=0,pageTimer,swapPair=[]
function finishSlide(seq=pageSeq){
 if(seq!==pageSeq)return
 clearTimeout(pageTimer)
 for(const a of swapPair)a.cancel()
 swapPair=[]
 for(let j=0;j<2;j++){
  const p=$(j?'inPane':'pane')
  p.classList.toggle('parked',j!==mode);p.inert=j!==mode
 }
 movingPage=false
 $('phoneTabs').classList.remove('syncing')
 document.querySelectorAll('#phoneTabs [role=tab]').forEach((e,k)=>e.setAttribute('aria-selected',String(k===mode)))
 refreshGlass();readNext()
}
function slidePage(i){
 if(drag)releaseInput();else stopCoast()
 closeChoice()
 if(i===mode){render();return}
 if(flashMode)flashCommand(i===1?'pause':'open')
 const from=$(mode?'inPane':'pane'),to=$(i?'inPane':'pane'),dir=i>mode?1:-1
 const seq=++pageSeq
 // Both lists keep their DOM, decoded images and independent scroll offsets.
 // Reversing a gesture continues from the compositor's current position.
 const returning=movingPage
 const start=n=>{const s=getComputedStyle(n);return {transform:s.transform,opacity:s.opacity}}
 const exitStart=returning?start(from):{transform:'translate3d(0,0,0)',opacity:1}
 const enterStart=returning?start(to):{transform:'translate3d('+(dir*96)+'%,0,0)',opacity:.25}
 for(const a of swapPair)a.cancel()
 movingPage=true;mode=i
 $('inPane').classList.remove('preheat')
 from.inert=true;to.inert=false;to.classList.remove('parked')
 $('navSend').classList.toggle('sel',!mode);$('navGet').classList.toggle('sel',!!mode)
 $('phoneTabs').classList.add('syncing');tab?.sync?.()
 const duration=limitMotion?70:returning?235:320
 measureMotion(duration)
 const timing={duration,easing:'cubic-bezier(.22,.72,.21,1)',fill:'both'}
 swapPair=[from.animate([exitStart,{transform:'translate3d('+(-dir*94)+'%,0,0)',opacity:0}],timing),
           to.animate([enterStart,{transform:'translate3d(0,0,0)',opacity:1}],timing)]
 swapPair[1].onfinish=()=>finishSlide(seq)
 clearTimeout(pageTimer);pageTimer=setTimeout(()=>finishSlide(seq),duration+105)
 render()
}
function warmInbox(){
 const prepare=()=>{
  if(document.hidden||drag||mode||movingPage)return
  syncRows(true)
  if(!mobile||!inbox.length||window.didWarmInbox)return
  window.didWarmInbox=true
  const p=$('inPane')
  for(const item of inbox.slice(0,10)){const img=item.el?.querySelector('img');if(img?.getAttribute('src')){img.loading='eager';img.decode?.().catch(()=>{})}}
  // Rasterise the first visible rows once, before the first tab gesture.
  p.classList.add('preheat')
  let count=0
  function done(){if(++count<4&&!movingPage&&!document.hidden)requestAnimationFrame(done);else p.classList.remove('preheat')}
  requestAnimationFrame(done)
 }
 if(window.requestIdleCallback)requestIdleCallback(prepare,{timeout:900});else setTimeout(prepare,160)
}
async function loadRecent(){
 if(demo)return
 try{
 const r=await api('recent')
 window.needsAccess=native&&!r.allowed;$('access').hidden=!window.needsAccess
 if(!r.items?.length)return
 const batch=r.items.map(f=>({file:f,local:true}))
 out=out.filter(o=>!o.local).concat(batch)
 if(!drag){syncRows(false);update()}

 }catch{}
}

// File handles never enter another device's preview. Decode only what the list needs.
function mediaKind(f){
 if(/^image\//i.test(f?.type)||/\.(avif|heic|heif|gif|png|jpe?g|jfif|bmp|webp|dng|tiff?)$/i.test(f?.name))return 'image'
 if(/^video\//i.test(f?.type)||/\.(mp4|m4v|mov|avi|3gp|webm|mkv|wmv|mpe?g|ts)$/i.test(f?.name))return 'video'
 if(/^audio\//i.test(f?.type)||/\.(wav|flac|m4a|mp3|aac|ogg|opus)$/i.test(f?.name))return 'audio'
 if(/^text\//i.test(f?.type)||/\.(txt|md|csv|log|json)$/i.test(f?.name))return 'text'
 return ''
}
function hasFrame(f){const type=mediaKind(f);return type==='image'||type==='video'}
function filePixels(o){
 const w=o.el?.querySelector('.art')?.clientWidth||Math.min(innerWidth*.42,240)
 return Math.min(768,Math.max(240,materialWidth(w)))
}
async function mediaSource(o,received){
 if(o.file instanceof Blob)return {src:URL.createObjectURL(o.file),owned:true}
 const id=received?o.id:o.file.fileId
 const src='/asset?id='+encodeURIComponent(id)+'&box='+(received?1:0)
 if(winShell)return {src}
 const res=await fetch(src,{method:'GET',headers,signal:AbortSignal.timeout?.(10000)})
 if(!res.ok)throw Error('找不到文件')
 return {src:URL.createObjectURL(await res.blob()),owned:true}
}
function dropSource(ref){if(ref?.owned)URL.revokeObjectURL(ref.src)}
function drawMedia(source,w,h,limit){
 if(!w||!h)throw Error('尚未读取到画面')
 const scale=Math.min(1,limit/Math.max(w,h))
 const c=document.createElement('canvas');c.width=Math.max(1,Math.round(w*scale));c.height=Math.max(1,Math.round(h*scale))
 const ctx=c.getContext('2d');ctx.drawImage(source,0,0,c.width,c.height)
 const url=c.toDataURL('image/jpeg',.86);c.width=c.height=1;return url
}
function videoStill(src,limit){
 return new Promise((ok,bad)=>{
  const v=document.createElement('video');v.muted=true;v.playsInline=true;v.preload='auto'
  let done=false,seeking=false
  const end=(url)=>{if(done)return;done=true;clearTimeout(timer);v.onloadedmetadata=v.onloadeddata=v.onseeked=v.onerror=null
   v.removeAttribute('src');v.load();url?ok(url):bad(Error('视频帧不可用'))}
  const grab=()=>{try{end(drawMedia(v,v.videoWidth,v.videoHeight,limit))}catch{end()}}
  const timer=setTimeout(()=>{if(v.readyState>=2)grab();else end()},5200)
  v.onloadedmetadata=()=>{if(v.duration>.1){seeking=true;try{v.currentTime=Math.min(.65,v.duration*.15)}catch{seeking=false}}}
  v.onloadeddata=()=>{if(!seeking)grab()};v.onseeked=grab;v.onerror=()=>end();v.src=src
 })
}
async function actualThumb(o,received){
 const f=received?o:o.file,kind=mediaKind(f),pixels=filePixels(o)
 if(!hasFrame(f))return ''
 if(native){
  const r=await api(received?'fetch':'thumb',{id:received?o.id:f.fileId,image:true,video:kind==='video',pixels})
  return r.url||''
 }
 const ref=await mediaSource(o,received)
 try{
  if(kind==='video')return await videoStill(ref.src,pixels)
  const input=new Image();input.decoding='async';input.src=ref.src
  await input.decode()
  return drawMedia(input,input.naturalWidth,input.naturalHeight,pixels)
 }finally{dropSource(ref)}
}
function paintThumbnail(o){
 const img=o.el?.querySelector('.art img')
 if(!img)return
 if(o.url){
  img.src=o.url;img.hidden=false;o.el.classList.remove('unavailable','waiting')
 }else{
  o.el.classList.remove('waiting');o.el.classList.add('unavailable');img.hidden=true
 }
}
const thumbJobs=new Set(),visibleCards=new Set()
const watchers=[];let reading=false
// Keep decoded photo/video covers near the viewport. Off-screen entries retain their
// original local handle; we can decode them at the same device resolution on return.
const decodedCovers=new Set()
function releaseColdCovers(){
 const limit=mobile?26:50
 if(decodedCovers.size<=limit||drag||busy)return
 for(const o of decodedCovers){
  if(decodedCovers.size<=limit)break
  if(!o.el?.isConnected){decodedCovers.delete(o);continue}
  if(visibleCards.has(o.el)||chosen.has(o)||o.reading||!o.url?.startsWith('data:image/'))continue
  const img=o.el.querySelector('.art img')
  if(!img)continue
  img.hidden=true;img.removeAttribute('src');o.el.classList.add('waiting')
  o.url='';o.tried=false;decodedCovers.delete(o)
 }
}
function rememberCover(o){
 if(!o.url||!o.el?.isConnected||!window.IntersectionObserver)return
 decodedCovers.delete(o);decodedCovers.add(o);releaseColdCovers()
}
function unwatchCard(el){decodedCovers.delete(el.entry);watchers[+el.received]?.unobserve(el);visibleCards.delete(el);thumbJobs.delete(el.entry)}
function watchThumbnail(o,el,received=false){
 el.entry=o;el.received=received
 if(!window.IntersectionObserver){visibleCards.add(el);if(!o.url&&hasFrame(received?o:o.file))thumbJobs.add(o);queueMicrotask(readNext);return}
 if(!watchers[+received])watchers[+received]=new IntersectionObserver(entries=>{
  for(const e of entries){
   const el=e.target,item=el.entry
   if(item.el!==el||!el.isConnected){visibleCards.delete(el);continue}
   if(e.isIntersecting){
    visibleCards.add(el)
    if(decodedCovers.delete(item))decodedCovers.add(item)
    if(!item.url&&!item.reading&&!item.tried&&hasFrame(el.received?item:item.file))thumbJobs.add(item)
   }else{visibleCards.delete(el);thumbJobs.delete(item)}
  }
  releaseColdCovers();readNext()
 },{root:$(received?'inFeed':'feed'),rootMargin:'180px 0px'})
 watchers[+received].observe(el)
}
async function resolvePreview(o,received){
 if(o.url||!hasFrame(received?o:o.file))return
 if(o.reading)return o.reading
 o.tried=true
 o.reading=actualThumb(o,received).then(url=>{if(url)o.url=url}).catch(()=>{}).finally(()=>{o.reading=null;paintThumbnail(o);rememberCover(o)})
 return o.reading
}
async function readNext(){
 if(reading||document.hidden||movingPage)return
 reading=true
 try{while(thumbJobs.size&&!document.hidden&&!drag&&!busy&&!movingPage){
  const o=Array.from(thumbJobs).find(o=>+o.el?.received===mode)||thumbJobs.values().next().value;thumbJobs.delete(o)
  if(o.url||o.reading||!o.el?.isConnected||!visibleCards.has(o.el))continue
  await resolvePreview(o,!!o.el.received)
  await new Promise(r=>setTimeout(r,12))
 }}finally{reading=false}
}
let inspection=null
function clearInspection(){
 const v=inspection
 if(!v)return
 inspection=null
 if(v.player){v.player.pause();v.player.removeAttribute('src');v.player.load()}
 dropSource(v.source)
}
async function inspectFile(o){
 if(drag||busy)return
 const f=o.file,kind=mediaKind(f)
 if(f.temporary&&f.packageName){
  const box=dialog(f.name,'package')
  const head=node('div','',box);head.className='receiptHead'
  const img=new Image();img.src=o.url||iconTile(extOf(f));head.append(img)
  const details=node('div','',head);node('strong',f.packageName,details);node('small',f.version+'  ·  '+fmt(f.size),details)
  node('p',f.parts>1?'包含 '+f.parts+' 个安装包，接收后需要支持分包安装的工具。':'已提取原始安装包，不包含应用数据。',box)
  return
 }
 if(native&&f.fileId&&RelayNative.openSource){RelayNative.openSource(f.fileId);return}
 clearInspection()
 const view=inspection={}
 const box=dialog(f.name,'viewer')
 const image=node('div','',box);image.className='mediaView'
 node('p',extOf(f)+'  ·  '+fmt(f.size),box)
 if(!native&&!demo&&f.fileId)option(box,'在文件夹中显示',()=>api('locate?id='+encodeURIComponent(f.fileId)).catch(()=>notify('无法定位原文件')))
 try{
  if(kind==='text'){
   const blob=f instanceof Blob?f.slice(0,65536):await (async()=>{const r=await fetch('/asset?id='+encodeURIComponent(f.fileId),{headers:{...headers,Range:'bytes=0-65535'}});if(!r.ok)throw Error();return r.blob()})()
   const body=await blob.text();if(view===inspection)node('pre',body+(f.size>65536?'\n…':''),image)
  }else if(kind){
   const ref=await mediaSource(o,false);if(view!==inspection){dropSource(ref);return}
   view.source=ref
   const el=node(kind==='image'?'img':kind,'',image)
   if(kind!=='image'){view.player=el;el.controls=true;el.preload='metadata';el.playsInline=true}
   el.onerror=()=>{if(view===inspection)image.textContent='此格式无法在应用内预览。'}
   el.src=ref.src
  }else image.textContent='文件详情'
 }catch{if(view===inspection)image.textContent='无法读取文件，请重新添加。'}
}
function fileRow(o,received){
 const el=document.createElement('div'),f=received?o:o.file,selected=!received&&chosen.has(o)
 el.className='file'+(selected?' on':'')+(f.packageName?' apkCover':'');el.entry=o
 el.innerHTML='<button type="button" class="art"></button><button type="button" class="caption"><strong></strong><small></small></button><span class="check">'+icon(received?(mobile&&!o.external?'down':'folder'):'ok')+'</span>'
 const art=el.firstChild,name=art.nextSibling,mark=el.lastChild
 const image=new Image();image.alt='';image.draggable=false;image.decoding='async';image.loading='lazy'
 art.setAttribute('aria-label',(received?'定位 ':'选择 ')+f.name)
 if(!received)art.setAttribute('aria-pressed',String(selected))
 name.setAttribute('aria-label',(received?'打开所在目录 ':'查看 ')+f.name);name.title=f.name
 mark.hidden=!selected&&!received;mark.setAttribute('aria-hidden','true')
 name.firstChild.textContent=f.name;name.lastChild.textContent=fmt(f.size)
 image.onload=()=>{
  if(!el.isConnected||received!==!!mode||movingPage)return
  el.classList.remove('waiting','unavailable')
  if(!received&&typeof prepareLift==='function')prepareLift()
  if(chosen.size<=7&&chosen.has(o)&&typeof prime==='function')prime(o,true)
  if(typeof refreshGlass==='function'&&el.getBoundingClientRect().bottom>innerHeight-152)refreshGlass()
 }
 art.append(image)
 if(o.url)image.src=o.url
 else if(hasFrame(f)){
  image.hidden=true;el.classList.add(o.tried&&!o.reading?'unavailable':'waiting')
 }else{image.dataset.ext=extOf(f);image.src=iconTile(image.dataset.ext)}
 if(mediaKind(f)==='video')art.classList.add('film')
 if(received&&canManageInbox()){
  const more=document.createElement('button')
  more.className='receiptMore';more.innerHTML=icon('dots');more.setAttribute('aria-label','管理 '+f.name)
  more.onclick=e=>{e.stopPropagation();receiptMenu(o)}
  mark.innerHTML=icon('ok');mark.classList.add('receiptTick');el.append(more)
 }
 el.oncontextmenu=e=>{e.preventDefault();if(received&&canManageInbox()&&!e.pointerType?.includes('touch')&&e.button===2)(selectingInbox?batchMenu():receiptMenu(o))}
 el.onpointerdown=e=>begin(e,el,received||name.contains(e.target)?null:o)
 name.onclick=()=>{if(!el.skip&&!busy){if(received)activateReceipt(o);else inspectFile(o)}}
 art.onclick=()=>{
  if(el.skip||busy)return
  if(received)return activateReceipt(o)
  if(!limitMotion)art.animate([{transform:'scale(.965)'},{transform:'scale(1.012)',offset:.58},{transform:'scale(1)'}],{duration:235,easing:'ease-out'})
  if(chosen.has(o))chosen.delete(o);else{chosen.add(o);prime(o,true)}
  const on=chosen.has(o)
  el.classList.toggle('on',on);mark.hidden=!on;art.setAttribute('aria-pressed',String(on));update();refreshGlass()
 }
 return el
}
