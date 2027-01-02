const native=typeof RelayNative!=='undefined',headers={Authorization:'Bearer '+location.hash.slice(1)}
let policy='stars',opening='',awaiting=null,otherGlow=false,first=true,seq=0,called=new Map(),lastAsk=0,identity='',stars={},demoTarget
function reply(n,o){let f=called.get(n);if(f){called.delete(n);f(o)}}
function nativeCall(route,args){return new Promise((ok,fail)=>{let n=++seq
 // Only transient reads and previews expire. A large file can legitimately take hours.
 const timer=['state','refresh','recent','thumb','fetch','hint','material'].includes(route)?setTimeout(()=>{
 if(called.delete(n))fail(Error('本机响应超时，请重试'))
 },route==='hint'?2500:10000):0
 called.set(n,o=>{clearTimeout(timer);if(o)ok(o);else fail(Error('连接已中断，请检查网络'))})
 try{RelayNative.call(n,route,JSON.stringify(args))}catch(e){clearTimeout(timer);called.delete(n);fail(e)}})}
async function api(route,args={},file){
 if(demo)return {}
 if(native){let result=await nativeCall(route,args);if(result.error)throw Error(result.error);return result}
 let name=route
 if(['decide','wait','put'].includes(route))name+='?id='+args.id+(route==='put'?'&i='+args.i+'&server='+args.server:'')
 if(route==='clipPut')name+='?id='+encodeURIComponent(args.id)+'&server='+encodeURIComponent(args.server)
 if(route==='put'&&args.more)name+='&more=1'
 if(route==='put'&&args.fileId){name+='&local='+encodeURIComponent(args.fileId);file=null}
 let res=await fetch('/'+name,{method:'POST',headers,cache:'no-store',body:file||JSON.stringify(args),signal:route==='put'||route==='clipPut'?undefined:AbortSignal.timeout?.(12000)})
 let data=await res.json();if(!res.ok)throw Error(data.error||'请求已失效');return data
}
const labels={stars:'仅星标自动接收',ask:'每次确认',all:'自动接收所有设备'}
let panelOrigin=null,panelMotion=null,closingPanel=false,panelTick=0,closeDeadline
function originTransform(panel){
 const b=panelOrigin.getBoundingClientRect()
 const dx=b.x+b.width/2-panel.offsetLeft-panel.offsetWidth/2
 const dy=b.y+b.height/2-panel.offsetTop-panel.offsetHeight/2
 return 'translate3d('+dx+'px,'+dy+'px,0) scale(.09)'
}
function closePanel(){
 const panel=$('modal')
 if(!panel.open||closingPanel)return
 cancelAnimationFrame(panelTick)
 if(!['settings','about'].includes(opening)||limitMotion||!panelOrigin){panel.close();return}
 closingPanel=true
 const style=getComputedStyle(panel),from={transform:style.transform,opacity:style.opacity}
 const end=originTransform(panel);measureMotion(236)
 panelMotion?.cancel()
 panel.classList.add('closing')
 function done(){
  if(!closingPanel)return
  closingPanel=false;clearTimeout(closeDeadline)
  panel.close();panel.classList.remove('closing');panelMotion?.cancel();panelMotion=null
 }
 closeDeadline=setTimeout(done,400)
 panelMotion=panel.animate([from,{transform:end,opacity:0}],{duration:236,easing:'cubic-bezier(.48,.04,.32,1)',fill:'forwards'})
 panelMotion.onfinish=done
}
$('modal').addEventListener('cancel',e=>{e.preventDefault();navigatePanelBack()})
function dialog(title,kind){
 clearTimeout(timer);$('toast').hidden=true;closeChoice()
 if(drag)releaseInput()
 opening=kind;$('modal').dataset.view=kind;$('modalTitle').textContent=title;$('dialogBody').replaceChildren();$('message').textContent=''
 if(!$('modal').open){const panel=$('modal'),trigger=document.activeElement===$('link')?$('link'):gear()
 panelOrigin=trigger
 panel.showModal();$('dialogBody').scrollTop=panel.scrollTop=0
 if(kind==='settings'&&!limitMotion)panelTick=requestAnimationFrame(()=>{
 if(!panel.open||opening!==kind||closingPanel)return
 measureMotion(333)
 panelMotion=panel.animate([{transform:originTransform(panel),opacity:0,easing:'cubic-bezier(.22,.65,.24,1)'},
 {transform:'translate3d(0,0,0) scale(1.022)',opacity:1,offset:.67,easing:'ease-out'},
 {transform:'scale(.995)',offset:.84},{transform:'scale(1)'}],{duration:333,easing:'linear'})
 })
 }
 return $('dialogBody')
}
function node(tag,text,parent){let el=document.createElement(tag);el.textContent=text;parent.append(el);return el}
function option(box,text,on,active=false){let el=node('button','',box);el.className='option'+(active?' selected':'');node('span',text,el);if(active)el.insertAdjacentHTML('beforeend',icon('ok'));el.onclick=on;return el}
for(const port of [$('feed'),$('inList')])port.addEventListener('scroll',()=>port.classList.toggle('fadedTop',port.scrollTop>6),{passive:true})
if(window.chrome?.webview)document.documentElement.classList.add('hostWindow')
let versionStamp,restyling=false
async function syncStyle(stamp){
 if(!stamp||native||demo||restyling||drag)return
 if(!versionStamp){versionStamp=stamp;return}
 if(versionStamp===stamp)return
 restyling=true
 try{
 const r=await fetch('/',{cache:'no-store'})
 if(!r.ok)return
 const html=await r.text(),updated=new DOMParser().parseFromString(html,'text/html').getElementById('relayStyle')
 if(updated?.textContent.includes('.transfer')){$('relayStyle').textContent=updated.textContent;tab?.refresh();versionStamp=stamp}
 }catch{}finally{restyling=false}
}
const scheme=matchMedia('(prefers-color-scheme: dark)')
let themePref='auto'
try{themePref=native?RelayNative.skin():localStorage.getItem('relaySkin')||'auto'}catch{}
function setSkin(choice){
 themePref=choice
 const dark=choice==='dark'||choice==='auto'&&(native?RelayNative.darkSystem():scheme.matches)
 const nextSkin=dark?'dark':'light',changed=document.documentElement.dataset.skin!==nextSkin
 document.documentElement.dataset.skin=nextSkin
 if(changed)document.querySelectorAll('.art img[data-ext]').forEach(img=>{img.src=iconTile(img.dataset.ext)})
 document.documentElement.style.colorScheme=dark?'dark':'light'
 window.chrome?.webview?.postMessage(dark?"dark":"light")
 if(native)RelayNative.appearance(choice,dark)
 else try{localStorage.setItem('relaySkin',choice)}catch{}
 tab?.refresh()
}
function glassOptions(box){
 node('h3','玻璃效果',box)
 const row=node('div','',box);row.className='rates glassChoice'
 for(const [id,label] of [['standard','标准'],['extreme','极致']]){
  const b=node('button',label,row)
  b.mark=()=>{b.classList.toggle('sel',glassChoice===id);b.setAttribute('aria-pressed',String(glassChoice===id))}
  b.onclick=()=>{setGlass(id);row.querySelectorAll('button').forEach(el=>el.mark())};b.mark()
 }
 node('p','标准柔化背景，极致保留通透折射。',box)
}
function skinOptions(box){
 node('h3','外观',box)
 const row=node('div','',box);row.className='rates skin'
 for(const [id,label] of [['auto','跟随系统'],['light','浅色'],['dark','深色']]){
 const b=node('button',label,row)
 const mark=()=>{b.classList.toggle('sel',themePref===id);b.setAttribute('aria-pressed',String(themePref===id))}
 b.onclick=()=>{setSkin(id);row.querySelectorAll('button').forEach(el=>el.mark())};b.mark=mark;mark()
 }
}
scheme.addEventListener?.('change',()=>{if(themePref==='auto')setSkin('auto')})
setSkin(themePref)

// Batch totals use bytes written to disk or handed to the TLS socket.
const sessions=new Map()
let sending=null,meterTimer
function meterSize(b){
 if(b>=1e9)return (b/1e9).toFixed(2)+' GB'
 if(b>=1e6)return (b/1e6).toFixed(1)+' MB'
 if(b>=1000)return (b/1000).toFixed(1)+' KB'
 return Math.ceil(b)+' B'
}
const stoppedBatches=new Set()
const meterKey=m=>m.out?'out':'in:'+m.id
function isFlashTransfer(){return !!sending?.direct||[...sessions.values()].some(s=>s.direct&&!s.done)}
function endBatch(m){
 const key=meterKey(m),s=sessions.get(key)
 if(s&&s.id!==m.id||!s&&(!m.out||sending?.id!==m.id))return
 const seen=stoppedBatches.has(m.id)
 if(m.cancelled){
  stoppedBatches.add(m.id)
  if(stoppedBatches.size>48)stoppedBatches.delete(stoppedBatches.values().next().value)
  if(m.out&&sending?.id===m.id)sending.cancelled=true
 }
 if(s){s.box.remove();sessions.delete(key)}
 drawMeters()
 if(!seen&&m.cancelled)notify(m.remote?'对方已取消传输':'已取消传输')
 else if(!m.cancelled&&!m.out&&s)notify('接收中断，未收完的文件已清理')
}
async function cancelBatch(s){
 if(s.done||s.cancelling)return
 s.cancelling=true;drawMeters()
 try{
  const answer=await api('cancel',{id:s.id,server:s.server,out:s.out})
  if(answer.ok===false){
   if(sessions.get(meterKey(s))===s&&!s.done)notify('正在确认文件是否已保存')
  }else endBatch({...s,cancelled:true})
 }catch{if(!stoppedBatches.has(s.id))notify('取消未确认，请重试')}
 finally{s.cancelling=false;drawMeters()}
}
function drawMeters(){
 const now=performance.now(),host=$('meters')
 for(const [id,s] of sessions){
 if(now-s.at>(s.done?1750:125000)){s.box.remove();sessions.delete(id);continue}
 const idle=now-s.progressAt,rate=idle>2600&&!s.done?0:s.speed
 const remaining=Math.max(0,s.total-s.bytes),sec=rate?Math.ceil(remaining/rate):0
 const pct=s.done?100:Math.min(99,Math.floor(100*s.bytes/Math.max(1,s.total)))
 const count=s.n>1?' '+s.i+'/'+s.n:''
 s.direction.textContent=(s.text?(s.done?'文字已发送':'发送文字') : s.done?(s.out?'已发送':'已接收'):(s.out?'发送中':'接收中'))+count
 if(s.waiting)s.direction.textContent='等待确认'
 s.velocity.textContent=s.cancelling?'正在取消':s.waiting?'等待对方':!remaining&&!s.done?'确认中':rate>0?(rate<1e5?(rate/1000).toFixed(1)+' KB/s':(rate/1e6).toFixed(rate>=1e7?1:2)+' MB/s'):s.done?'完成':idle>2600?'等待数据 '+Math.floor(idle/1000)+'s':'准备中'
 s.abort.hidden=s.done;s.abort.disabled=!!s.cancelling
 s.percent.textContent=pct+'%'
 s.track.style.transform='scaleX('+(s.done?1:Math.min(.998,s.bytes/Math.max(1,s.total)))+')'
 s.track.parentNode.setAttribute('aria-valuenow',pct)
 s.volume.textContent=meterSize(s.bytes)+' / '+meterSize(s.total)
 s.time.textContent=s.done?'已完成':s.waiting?'可随时取消':idle>7500&&remaining?'传输暂停，等待数据恢复':!remaining?'正在确认':'剩余 '+meterSize(remaining)+(sec?' · 约 '+(sec>=60?Math.ceil(sec/60)+' 分钟':sec+' 秒'):'')
 }
 if(window.chrome?.webview){
 const running=[...sessions.values()].filter(s=>!s.done)
 const sum=running.reduce((a,s)=>a+s.total,0)
 window.chrome.webview.postMessage("meter:"+(running.length?Math.min(999,Math.round(1000*running.reduce((a,s)=>a+s.bytes,0)/Math.max(1,sum))):-1))
 }
 host.hidden=!sessions.size
 document.body.classList.toggle('working',!!sessions.size)
 if(!sessions.size){clearInterval(meterTimer);meterTimer=null}
}
function meterTick(m){
 const id=meterKey(m)
 let s=sessions.get(id)
 if(m.fail||m.cancelled)return endBatch(m)
 if(stoppedBatches.has(m.id))return
 if(m.out&&(!sending||m.id!==sending.id))return
 const now=performance.now()
 if(!s||s.id!==m.id){
 if(s)s.box.remove()
 const box=node('div','',$('meters'));box.className='transfer'
 const top=node('div','',box),bar=node('div','',box),bottom=node('div','',box)
 bar.className='meterLine';bar.setAttribute('role','progressbar');bar.setAttribute('aria-label',m.out?'发送进度':'接收进度')
 s={id:m.id,box,out:m.out,text:!!m.text,bytes:0,at:now,ref:now,prev:0,speed:0,direction:node('b','',top),velocity:node('strong','',top),percent:node('b','',top),track:node('i','',bar),volume:node('span','',bottom),time:node('span','',bottom)}
 s.server=m.server;s.direct=!!m.direct;s.progressAt=now;s.samples=[{t:m.clock??now,bytes:m.bytes||0}];s.sampleClock=m.clock!=null
 s.abort=node('button','取消',top);s.abort.type='button';s.abort.className='cancelTransfer'
 s.abort.setAttribute('aria-label',m.out?'取消发送':'取消接收')
 s.abort.onclick=()=>cancelBatch(s)
 sessions.set(id,s)
 }
 if(s.done)return
 if(m.server)s.server=m.server
 if(m.direct)s.direct=true
 s.waiting=!!m.waiting
 const changed=m.bytes>s.bytes
 if(changed)s.progressAt=now
 s.total=m.total;s.i=m.i;s.n=m.n;s.bytes=Math.max(s.bytes,Math.min(s.total,m.bytes))
 // Use monotonic byte samples from the transfer loop, independent of WebView paint intervals.
 const t=m.clock??now
 if(s.sampleClock!==(m.clock!=null)){s.samples=[{t,bytes:s.bytes}];s.sampleClock=m.clock!=null}
 if(changed&&t>s.samples[s.samples.length-1].t){
  s.samples.push({t,bytes:s.bytes})
  while(s.samples.length>2&&s.samples[1].t<t-2000)s.samples.shift()
  const first=s.samples[0],dt=t-first.t
  if(dt>=140||m.done&&dt>=50)s.speed=1000*(s.bytes-first.bytes)/dt
 }
 s.at=now;s.done=!!m.done
 if(!meterTimer)meterTimer=setInterval(drawMeters,400)
 drawMeters()
}
function transferTick(m){
 if(m.cancelled){endBatch(m);return}
 if(!m.out)return meterTick(m)
 if(!sending||sending.id!==m.id||sending.i!==m.i)return
 if(!m.fail)meterTick({...sending,clock:m.clock,bytes:sending.base+m.bytes})
}
function appBack(){
 if(closeChoice())return true
 if($('modal').open){navigatePanelBack();return true}
 if(drag){finish({pointerId:drag.id});return true}
 if(mode===1&&selectingInbox){leaveInbox();return true}
 if(mode===1){switchMode(0);return true}
 if(flashMode){chooseTransport(false);return true}
 return false
}

const winShell=!native&&!demo&&!!window.chrome?.webview?.postMessage
let winOptions='',desktopPlace=null,locationPrompted=false,folderChanged=false
function locationUI(box,first=false){
 const run=k=>window.chrome.webview.postMessage('desktop:'+k)
 const place=desktopPlace
 if(!place)return
 if(first){
  const mark=node('div','',box);mark.className='locationIcon';mark.innerHTML=icon('folder')
  node('p','选择接收文件夹。以后也可以在设置里更改，已收到的文件会留在原处。',box)
 }else node('h3','接收文件夹',box)
 const loc=node('div',place.path,box);loc.className='folderPath';loc.title=place.path
 if(first){
  const pick=node('button','选择文件夹',box);pick.className='primary';pick.id='firstFolder';pick.onclick=()=>run('folder-pick')
  option(box,'使用默认位置',()=>run('folder-default'))
 }else{
  sheetAction(box,'folder','更改接收文件夹…',()=>run('folder-pick')).id='changeFolder'
  option(box,'打开接收文件夹',()=>run('inbox'))
  if(place.path!==place.defaultPath)option(box,'恢复默认位置',()=>run('folder-default'))
 }
}
function syncPlace(place){
 if(!winShell||!place)return
 const changed=folderChanged||desktopPlace?.path!==place.path
 desktopPlace=place
 if(folderChanged&&place.ready){
  folderChanged=false
  if(opening==='storage')closePanel()
  notify('接收位置已更新')
 }
 if(changed&&opening==='settings')settings()
 if(!place.ready&&!locationPrompted&&!$('modal').open&&!document.hidden&&!activeChoice&&!busy&&!drag&&!shownNote){
  locationPrompted=true
  locationUI(dialog('收到的文件存在哪里？','storage'),true)
 }
}
function desktopPrefs(box){
 locationUI(box)
 node('h3','启动与窗口',box)
 const run=key=>window.chrome.webview.postMessage('desktop:'+key)
 if(!winOptions){run('read');return}
 const group=node('div','',box);group.className='switchGroup'
 const toggle=(name,i,key,invert=false)=>{
  const b=node('button',name,group);b.type='button';b.setAttribute('role','switch')
  b.dataset.pref=key;b.setAttribute('aria-checked',String((winOptions[i]==='1')!==invert))
  b.onclick=()=>run(key)
 }
 toggle('登录后自动启动到托盘',0,'startup')
 toggle('最小化时收起到托盘',1,'min')
 toggle('关闭窗口时留在托盘',2,'close',true)
 node('p',winOptions[2]==='1'?'关闭窗口将退出 Relay，并停止接收。':'关闭窗口后仍能接收文件。',box)
 const actions=node('div','',box);actions.className='windowActions'
 option(actions,'收起到托盘',()=>{closePanel();run('tray')})
 option(actions,'退出 Relay',()=>run('quit'))
}
if(winShell)window.chrome.webview.addEventListener?.('message',({data})=>{
 if(data==='github-error')projectStatus('打不开浏览器，请复制项目链接')
 if(data==='github-copied')projectStatus('已复制项目链接')
 if(data==='github-copy-error')projectStatus('剪贴板正忙，请稍后重试')
 if(data==='folder-error'){
  const msg='无法写入此文件夹，请检查磁盘连接和权限。'
  if($('modal').open)$('message').textContent=msg
  else notify(msg)
 }
 if(data==='folder-saved'){folderChanged=true;wakeRelay()}
 if(data==='incoming-clip')wakeRelay()
 if(data==='prefs-error')notify('设置未保存，请检查登录启动项或系统权限')
 if(typeof data==='string'&&/^prefs:[01]{3}$/.test(data)){
 const focus=document.activeElement?.dataset?.pref,changed=winOptions!==data.slice(6)
 winOptions=data.slice(6)
 if(changed&&opening==='settings'){settings();if(focus)document.querySelector('[data-pref="'+focus+'"]')?.focus({preventScroll:true})}
 }
})
let settingsOffset=0
const release=document.querySelector('meta[name="relay-version"]').content
const projectURL='{{RELAY_REPOSITORY}}'
function settingsPeers(){
 const list=$('settingsPeers');if(!list||opening!=='settings')return
 const focused=document.activeElement?.dataset?.trustId
 list.replaceChildren()
 if(!peers.length)node('p','请在另一台设备上打开 Relay。',list)
 for(const p of peers){
  const b=option(list,(p.star?'★  ':'☆  ')+p.name,()=>toggleStar(p),p.star)
  b.dataset.trustId=p.id;b.setAttribute('aria-pressed',String(!!p.star))
  node('small',(p.online?'在线':'离线')+'  ·  '+p.id.slice(0,12).toUpperCase(),b.firstChild)
  if(focused===p.id)b.focus({preventScroll:true})
 }
}
function navigatePanelBack(){
 if(closingPanel)return
 if(opening!=='about'){closePanel();return}
 settings()
 $('dialogBody').scrollTop=settingsOffset
 $('aboutRelay')?.focus({preventScroll:true})
 animateSubpage(false)
}
$('aboutBack').onclick=navigatePanelBack
$('modal').addEventListener('keydown',e=>{
 if(opening==='about'&&e.altKey&&e.key==='ArrowLeft'){e.preventDefault();navigatePanelBack()}
})
function animateSubpage(forward){
 if(limitMotion)return
 $('dialogBody').animate([{opacity:.32,transform:'translateX('+(forward?20:-14)+'px)'},{opacity:1,transform:'none'}],{duration:210,easing:'cubic-bezier(.2,.8,.22,1)'})
}
function projectStatus(text){
 if(opening==='about'&&$('projectStatus'))$('projectStatus').textContent=text
}
function showAbout(){
 if(closingPanel||opening!=='settings')return
 settingsOffset=$('dialogBody').scrollTop
 const box=dialog('关于 Relay','about')
 const hero=node('div','',box);hero.className='aboutHero'
 const mark=node('img','',hero);mark.width=mark.height=76;mark.alt='';mark.src='data:image/png;base64,{{RELAY_MARK}}'
 node('strong','Relay',hero)
 node('span',(native?'Android':winShell?'Windows x64':'网页版')+'   ·   '+release,hero).id='aboutVersion'
 node('p','在附近设备间传送文件和临时文字',hero)
 const link=node('a','',box)
 Object.assign(link,{id:'projectLink',href:projectURL,target:'_blank',rel:'noopener noreferrer',referrerPolicy:'no-referrer',title:projectURL})
 const text=node('div','',link)
 node('strong','GitHub 项目',text);node('span',new URL(projectURL).pathname.slice(1),text)
 link.insertAdjacentHTML('beforeend','<svg width="20" height="20" fill="none" viewBox="0 0 24 24" aria-hidden="true"><path d="M7 17 17 7M7 7h10v10" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>')
 if(winShell)link.onclick=e=>{e.preventDefault();window.chrome.webview.postMessage('desktop:github')}
 const copy=node('button','复制链接',box);copy.id='copyProject'
 copy.onclick=async()=>{
  if(winShell){window.chrome.webview.postMessage('desktop:copy-github');return}
  try{await navigator.clipboard.writeText(projectURL);projectStatus('已复制项目链接')}
  catch{projectStatus('请长按或右键点击项目链接进行复制')}
 }
 const status=node('div','',box);status.id='projectStatus';status.setAttribute('role','status')
 if(identity)node('div','本机标识   '+identity.slice(0,12).toUpperCase(),box).className='localId'
 box.scrollTop=0;$('aboutBack').focus({preventScroll:true});animateSubpage(true)
}
function aboutEntry(box){
 node('h3','应用',box)
 const entry=option(box,'关于 Relay',showAbout)
 entry.id='aboutRelay'
 node('span',release+'   ›',entry).className='entryValue'
}
function settings(){
 if(closingPanel)return
 if(native&&typeof RelayNative.presentSettings==='function'&&!$('modal').open){
  if(drag)releaseInput();else stopCoast()
  const b=gear().getBoundingClientRect()
  RelayNative.presentSettings((b.left+b.width/2)/innerWidth,(b.top+b.height/2)/innerHeight)
  return
 }
 const scroll=opening==='settings'?$('dialogBody').scrollTop:0
 let box=dialog('设置','settings');skinOptions(box);glassOptions(box);ratesPanel(box);if(winShell)desktopPrefs(box);
 if(native&&typeof RelayNative.capabilities==='function'){
 const cap=RelayNative.capabilities(),on=!!(cap&1),float=!!(cap&4)
 node('h3','后台与悬浮窗',box)
 function row(label,action,active){
   return option(box,label,()=>RelayNative.configure(action),!!active)
 }
 row('后台接收　'+(on?(cap&32?'运行中':'正在启动'):'已关闭'),'keep',on)
 row('熄屏传输加速　'+(cap&64?'已开启':'已关闭'),'enhanced',cap&64)
 node('p','仅在熄屏传文件时使用高性能 Wi-Fi，完成后自动释放。待机时保持低频发现。',box)
 row('电池白名单　'+(cap&2?'已允许':'去申请'),'battery',cap&2)
 row('悬浮窗权限　'+(float?'已允许':'去授权'),'overlay',float)
 row('跨应用光效　'+(!on?'需开启后台接收':!float?'需授权':cap&8?'已开启':'已关闭'),!on?'keep':!float?'overlay':'edge',on&&float&&(cap&8))
 const brand=RelayNative.brand().toLowerCase()
 const hw=/huawei|honor/.test(brand),vivo=/vivo|iqoo/.test(brand),samsung=brand.includes('samsung')
 row('休眠联网与后台管理  ›','power',false)
 node('p',hw?'电池 → 更多电池设置 → 休眠时始终保持网络连接。应用信息 → 耗电详情 → 启动管理，允许 Relay 自启动和后台活动。':vivo?'电池 → 后台耗电管理 → Relay，允许后台高耗电。若系统提供「睡眠模式」或「休眠联网」，检查是否限制了夜间网络。':samsung?'电池 → 后台使用限制 → 从不休眠的应用，添加 Relay。也可在应用信息 → 电池中选择不受限制。':'在系统电池设置中允许 Relay 后台运行。若有休眠联网选项，请允许休眠时使用 Wi-Fi。',box)
 row('应用信息与权限  ›','detail',false)
 node('p','系统限制某项权限时，请先核实安装来源。悬浮窗仅用于跨应用预览，不授权也能互传。',box)
 row('常驻通知　'+(cap&16?'已允许':'去授权'),'notice',cap&16)
 node('p','只为星标设备显示边缘粒子和拖动预览。锁屏时隐藏，撤回后自动消失。允许电池白名单有助于持续接收，可能增加耗电。',box)
 }
 node('h3','接收与信任',box)
 node('p','同一 Wi-Fi 下自动发现。两端分别设置接收权限。',box)
 for(let k of ['stars','ask','all'])option(box,labels[k],async()=>{if(k==='all'&&!confirm('允许当前及以后局域网中的所有 Relay 设备直接发送文件到本机？'))return;await api('mode',{mode:k});policy=k;settings()},policy===k)
 if(native){
 node('h3','默认保存位置',box)
 const folder=RelayNative.place()
 option(box,'应用内收件箱',()=>{RelayNative.placeMode(false);settings()},!folder)
 if(RelayNative.downloads())option(box,'内部存储 / Download / RELAY',()=>{RelayNative.placeMode(true);settings()},folder==='downloads')
 option(box,folder&&folder!=='downloads'?folder:'选择其他文件夹…',()=>RelayNative.askFolder(),!!folder&&folder!=='downloads')
 node('p','退到后台时只自动接收星标设备，逐次确认模式除外。',box)}
 node('h3','我的设备',box)
 node('div','',box).id='settingsPeers';settingsPeers();aboutEntry(box)
 if(scroll)box.scrollTop=scroll
}
function toggleStar(p){if(p.online||p.star)changeTrust(p,!p.star)}
async function changeTrust(p,on){
 try{await api('star',{id:p.id,on});p.star=on;touchCue('star');deviceUI();document.querySelectorAll('.star').forEach(b=>{if(b.dataset.peer===p.id)b.classList.add('bounce')});if(opening==='settings')settingsPeers();notify(on?'已加入星标':'已取消星标')}catch(e){notify(e.message)}
}
$('link').onclick=$('settings').onclick=$('inSettings').onclick=settings
$('close').onclick=()=>closePanel()
$('modal').onclose=()=>{if($('modal').open)return;if(opening==='compose'&&!writingText)clearDraft();if(opening==='note')discardNote();clearInspection();panelMotion?.cancel();panelMotion=null;panelOrigin=null;if(opening==='request'&&awaiting){api('decide',{id:awaiting.id,ok:false}).catch(()=>{});awaiting=null}opening=''}
function switchMode(i){slidePage(i)}
$('navSend').onclick=()=>switchMode(0);$('navGet').onclick=()=>switchMode(1)
$('more').onclick=()=>{
 let box=dialog('文件选项','files')
 option(box,'全选',()=>{chosen=new Set(out);render();closePanel()})
 option(box,'取消选择',()=>{chosen.clear();render();closePanel()})
 option(box,'移出所选文件',()=>{for(const o of chosen){if(o.url?.startsWith('blob:'))URL.revokeObjectURL(o.url);if(native&&o.file.temporary)api('releaseTemp',{id:o.file.fileId}).catch(()=>{})}out=out.filter(o=>!chosen.has(o));chosen.clear();render();closePanel()})
 node('p','移出只清理列表，不影响原文件。',box)}
function picked(batch){if(batch.length){const list=batch.map(f=>({file:f,url:f.url}));append(list)}}
function append(list){out=list.concat(out);chosen=new Set(list);switchMode(0);$('feed').scrollTop=0;return true}
function add(ff){
 let list=[];for(let file of ff){
 list.push({file})}
 return list.length&&append(list)}
$('choose').onclick=$('pick').onclick=e=>chooseMenu(e.currentTarget)
$('clipboard').onclick=$('pasteDesk').onclick=e=>composeText(e.currentTarget)
$('input').onchange=()=>{add($('input').files);$('input').value=''}

let motion=null,queuedMotion=null,writing=false,lastWrite=0,flushTimer,keepAlive,fadeRemote,sentCard=null
async function flushMotion(){
 if(writing||!queuedMotion)return
 clearTimeout(flushTimer)
 const wait=23-(performance.now()-lastWrite)
 if(wait>1&&!queuedMotion.end&&queuedMotion.a>0){flushTimer=setTimeout(flushMotion,wait);return}
 const m=queuedMotion;queuedMotion=null;writing=true;lastWrite=performance.now()
 const card=m.card
 try{await api('hint',{...m,card:card===sentCard?undefined:card});sentCard=m.end?null:card}
 catch{sentCard=null}finally{writing=false;flushMotion()}
}
function emit(a,y,s){
 if(a<=.001){if(motion)endMotion();return}
 const server=drag?drag.dest:peer
 if(!server)return
 const cut=drag?.cut??-1,tilt=drag?.tilt??0,card=cut>-.08?cardFor(drag):undefined
 motion={server,a,y,side:s,card,cut,tilt}
 if(demo){if(parent!==window)parent.postMessage({relay:1,scripted:!!drag?.scripted,a,y,side:-s,cut,tilt,card:card===sentCard?undefined:card},'*');sentCard=card;return}
 queuedMotion=motion;flushMotion()
 clearTimeout(keepAlive);keepAlive=setTimeout(()=>{if(motion)emit(motion.a,motion.y,motion.side)},180)
}
function endMotion(){
 if(!motion)return
 if(demo)parent.postMessage({relay:1,scripted:true,a:0,y:motion.y,side:-motion.side},'*')
 else{queuedMotion={...motion,card:undefined,a:0,end:true};flushMotion()}
 motion=null;sentCard=null;clearTimeout(keepAlive)
}
addEventListener('pagehide',endMotion)
function edgeMotion(m){
 if(m.meter){transferTick(m.meter);return}
 if(!native&&!demo)return // Windows draws incoming motion once, at the monitor edge.
 if(m.select){selectedGlow(m.side);return}
 if(m.arrive){if(!drag&&!busy){orient(m.side);flash(m.y,true)}return}
 clearTimeout(fadeRemote)
 if(drag||busy||motion||playingUntil){if(!m.a)retireCard();return}
 renderEdgeCard(m)
 if(!m.a){if(otherGlow)light(0,where);otherGlow=false;return}
 otherGlow=true;orient(m.side);light(m.a,m.y,true)
 fadeRemote=setTimeout(()=>{retireCard();if(!drag&&!busy&&!motion&&otherGlow){light(0,where);otherGlow=false}},570)
}
async function watchEdge(){
 try{const res=await fetch('/motion',{headers,cache:'no-store'})
 if(!res.ok)throw Error()
 const reader=res.body.pipeThrough(new TextDecoderStream()).getReader()
 let part=''
 for(;;){const {value,done}=await reader.read();if(done)break
 const lines=(part+value).split('\n');part=lines.pop()
 for(const line of lines)if(line)edgeMotion(JSON.parse(line))}
 }catch{}setTimeout(watchEdge,1300)
}
if(!demo&&!native)watchEdge()
function showArrival(o){
 if(!native&&!demo)return
 const el=new Image();el.src=o.url||iconTile(extOf(o));el.style.cssText='position:fixed;z-index:12;width:var(--tile-width);height:calc(var(--tile-width)*.75);object-fit:cover;border-radius:12.5% / 16.667%;pointer-events:none;top:'+o.y*100+'%;'+(o.side===1?'left:0':'right:0');document.body.append(el)
 el.animate([{transform:'translate('+(-o.side*110)+'%,-50%) scale(.55)',opacity:0},{transform:'translate('+(o.side*20)+'%,-50%) scale(1.08)',opacity:1},{transform:'translate('+(o.side*146)+'%,-44%) scale(.7)',opacity:0}],{duration:930,easing:'cubic-bezier(.2,.64,.32,1)'}).onfinish=()=>el.remove()}
function showEdge(s,y){if(!native&&!demo)return;orient(s);flash(y,true)}
const delay=ms=>new Promise(r=>setTimeout(r,ms))
async function send(arr,y,s,opts={}){
 if(!arr.length||busy)return
 const p=recipient(opts.target||peer)
 if(!p||p.id!==peer){notify(peers.some(k=>k.online)?'请先点选一台在线设备':'请在对方设备打开 Relay');return}
 if(arr.length>256){notify('请分批发送，每次最多 256 项');return}
 const to=p.id;busy=true;update();orient(s)
 try{
 if(opts.animate)await opts.animate(to)
 if(!recipient(to)||peer!==to)throw Error('接收设备已离线')
 flash(y)
 if(demo){
 await delay(370);const data=arr.map(o=>({name:o.file.name,size:o.file.size,file:o.file,id:Math.random()+'',side:-s,y}))
 if(parent!==window)parent.postMessage({relay:1,items:data},'*');else demoReceive(data)
 }else{
 let items=arr.map(o=>({name:o.file.name,size:o.file.size}))
 let res=await api('offer',{to,server:to,items,y,side:s}),id=res.id
 const total=items.reduce((a,b)=>a+b.size,0)
 sending={out:true,text:!!opts.text,id,total,base:0,n:arr.length,i:1,server:to,direct:!!p.flash}
 if(res.state==='pending'){light(0,y);meterTick({...sending,bytes:0,waiting:true})}
 while(res.state==='pending'){
  await delay(400);if(sending.cancelled)throw Error('已取消传输')
  res=await api('wait',{id,server:to})
 }
 if(res.state!=='ok')throw Error(res.state==='cancelled'?'对方已取消传输':'对方已拒绝')
 for(let [i,o] of arr.entries()){
 if(sending.cancelled)throw Error('已取消传输')
 sending.i=i+1;meterTick({...sending,bytes:sending.base})
 let f=o.file,args={id,i,more:i+1<arr.length,server:to,size:f.size,fileId:f.fileId}
 $('foot').textContent='正在发送　'+(i+1)+' / '+arr.length+'　·　'+fmt(f.size)
 if(native&&!f.fileId)throw Error('请重新添加这个文件')
 const ack=await api('put',args,f);if(sending.cancelled)throw Error('已取消传输');if(!ack?.ok)throw Error('对方未确认收到文件')
 sending.base+=f.size;meterTick({...sending,bytes:sending.base,done:i+1===arr.length});chosen.delete(o)
 }}
 if(!native||!sessions.size)notify(opts.text?'文字已发送':'已发送 '+arr.length+' 个文件');return true
 }catch(e){const cancelled=sending?.cancelled;if(sending)meterTick({...sending,fail:true});else if(opts.gesture)returnCards(opts.gesture);light(0,y);if(!cancelled)notify(e.message);return false}finally{sending=null;busy=false;syncRows(false);update();readNext()}
}
async function preview(o){return resolvePreview(o,true)}
async function save(o){
 if(!native&&!demo){try{await api('reveal',{id:o.id})}catch{notify('文件已移动或无法打开收件目录')}return}
 if(native){RelayNative.save(o.id,o.name);return}
 try{let blob=o.file;if(!blob){let r=await fetch('/get?id='+o.id,{headers});if(!r.ok)throw Error();blob=await r.blob()}
 let a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download=o.name;a.click();setTimeout(()=>URL.revokeObjectURL(a.href),30000)}catch{notify('未能保存文件')}}
let lastArrival
async function arriving(items,silent=false){
 if(!items.length)return;let o=items[0]
 if(silent){if(mode)render();else warmInbox();return}
 const fresh=!o.batch||o.batch!==lastArrival
 lastArrival=o.batch
 if(fresh&&!drag&&!busy)showEdge(o.side,o.y)

 if(!drag&&!busy&&!mode&&fresh&&!$('modal').open&&!activeChoice)switchMode(1)
 else if(!mode)warmInbox()
 else if(mode)render()
 if(fresh&&!document.hidden){await preview(o)
 if(!drag&&!document.hidden&&(!hasFrame(o)||o.url))showArrival(o)}

}
function demoReceive(items){inbox=items.concat(inbox);arriving(items)}
async function answer(o,ok){
 awaiting=null;opening='';closePanel()
 try{await api('decide',{id:o.id,ok,server:identity});if(ok)showEdge(o.side,o.y)}catch{notify('请求已过期')}}
function ask(o){
 awaiting=o;let box=dialog(o.clip?'接收临时文字？':'接收 '+o.items.length+' 个文件？','request')
 node('p',o.name+'  ·  '+o.from.slice(0,12).toUpperCase(),box)
 if(o.clip)node('p',fmt(o.size)+' · 仅临时显示，不会存为文件。',box)
 for(let f of (o.items||[]).slice(0,5))node('p',f.name+'  ·  '+fmt(f.size),box)
 if(o.items?.length>5)node('p','另有 '+(o.items.length-5)+' 项',box)
 let b=node('button',o.clip?'接收文字':'接收本批',box);b.className='primary';b.onclick=()=>answer(o,true);option(box,'拒绝',()=>answer(o,false))
}
let refreshing=false
async function refreshPeers(offline=''){
 if(refreshing||drag)return
 refreshing=true
 const btn=$(mode?'inRefresh':'refresh')
 btn.setAttribute('aria-busy','true')
 if(!limitMotion)btn.firstElementChild.animate([{transform:'rotate(0)'},{transform:'rotate(360deg)'}],{duration:800,easing:'cubic-bezier(.22,.65,.26,1)'})
 try{
 const data=await api('refresh');wakeRelay()
 if(data.lan===false&&!flashMode){notify('未连接局域网');return}
 await delay(1050)
 const count=visibleRelayPeers().length
 if(flashMode&&!mode){readFlash(true);notify(count?'已连接 '+count+' 台设备':'正在查找闪连设备');return}
 if(offline&&!peers.some(p=>p.name===offline&&p.online))notify(offline+' 已离线')
 else notify(count?'已发现 '+count+' 台在线设备':'暂未发现设备，请在同一 Wi-Fi 打开 Relay')
 }catch{notify('刷新失败，请检查网络连接')}
 finally{refreshing=false;btn.removeAttribute('aria-busy')}
}
$('refresh').onclick=$('inRefresh').onclick=()=>flashMode&&!mode&&!flashInfo.connected?flashCommand('retry'):refreshPeers()
// Read the latest receipts first. Older pages are local data, never arrival animations.
let pendingOlder='',historyLoading=false,historyWarning=false
async function loadOlder(){
 if(!native||historyLoading||!pendingOlder||drag||asleep||removingReceipt||document.hidden)return
 historyLoading=true
 const before=pendingOlder,revision=receiptRevision
 try{
  const page=await api('history',{before})
  if(removingReceipt||revision!==receiptRevision){pendingOlder=inbox.at(-1)?.id||'';return}
  if(pendingOlder!==before)return
  const existing=new Set(inbox.map(o=>o.id))
  const rows=page.files.reverse().filter(o=>!existing.has(o.id))
  inbox.push(...rows)
  pendingOlder=page.older||''
  if(!pendingOlder&&rows.length&&!drag){if(mode)render();else warmInbox()}
 }catch{if(!historyWarning){historyWarning=true;notify('早期收件记录读取失败，将重试')}}
 finally{historyLoading=false}
 if(pendingOlder&&before!==pendingOlder)setTimeout(loadOlder,32)
}
let sharesReady=false
function shareTextPrompt(value){
 const box=dialog('分享文字','sharedText')
 const preview=node('div',value,box);preview.className='sharedPreview'
 const list=node('div','',box)
 let stamp=null
 window.refreshShareTargets=()=>{
  if(opening!=='sharedText'||!box.isConnected){window.refreshShareTargets=null;return}
  const online=visibleRelayPeers()
  const key=JSON.stringify(online)
  if(key===stamp)return
  stamp=key;list.replaceChildren()
  node('p',online.length?'选择接收设备，下一步可编辑文字':'正在寻找设备，发现后可选择接收方',list)
  for(const p of online)sheetAction(list,p.type==='pc'?'pc':'phone',p.name,()=>{
   if(!recipient(p.id)){notify('该设备已离线');return}
   peer=pickedTarget=p.id;deviceUI();draft=value;window.refreshShareTargets=null
   composeText($('clipboard'))
  })
  if(!online.length)sheetAction(list,'sync','重新查找',()=>api('refresh').catch(()=>{}))
 }
 window.refreshShareTargets()
}
function drainShares(){
 if(!native||!sharesReady||!RelayNative.nextShare||busy||drag||writingText||document.hidden||asleep||$('modal').open||activeChoice)return
 let payload=RelayNative.nextShare()
 if(!payload)return
 try{
  const item=JSON.parse(payload)
  if(item.error){notify(item.error);return}
  if(mode)switchMode(0)
  if(item.files?.length){
   picked(item.files)
   notify('已添加 '+item.files.length+' 个文件'+(item.skipped?'，另有 '+item.skipped+' 项未读取':' · 长按拖动发送'))
  }else if(item.text)shareTextPrompt(item.text)
 }catch{notify('无法打开分享内容，请重新分享')}
}
let cursor,pollTimer=0,readingState=false,asleep=false
// Save tiny, process-local handles only. No data URLs, text messages, or localStorage.
window.relayIdleState=()=>{
 if(busy||writingText||removingReceipt||drag||draft||awaiting||$('modal').open&&opening!=='note')return null
 return {mode,server:peer,sendY:$('feed').scrollTop,inY:$('inList').scrollTop,
  inSelection:selectingInbox?[...receiptSet]:null,
  rows:out.filter(o=>!o.local&&o.file?.fileId).map(o=>{
   const {fileId,name,type,size,ts,packageName}=o.file
   return {fileId,name,type,size,ts,packageName}
  }),selected:[...chosen].map(o=>o.file.fileId)}
}
function restoreRelay(){
 if(!native||!RelayNative.restoreUi)return null
 try{
  const state=JSON.parse(RelayNative.restoreUi()||'null')
  if(!state)return null
  out=state.rows.map(file=>({file}))
  const ids=new Set(state.selected);chosen=new Set(out.filter(o=>ids.has(o.file.fileId)))
  render()
  return state
 }catch{return null}
}
async function startPage(){
 const restored=restoreRelay()
 const tasks=[poll(),loadRecent()]
 if(!restored){await tasks[0];return}
 await Promise.all(tasks)
 const ids=new Set(restored.selected)
 chosen=new Set(out.filter(o=>ids.has(o.file.fileId)))
 if(restored.server&&recipient(restored.server)){peer=pickedTarget=restored.server;deviceUI()}
 if(restored.inSelection){
  const before=new Set(restored.inSelection)
  receiptSet=new Set(inbox.filter(o=>before.has(o.id)).map(o=>o.id))
  selectingInbox=true
 }
 syncRows(false);syncRows(true)
 if(restored.mode===1&&mode===0)switchMode(1)
 else render()
 $('feed').scrollTop=restored.sendY;$('inList').scrollTop=restored.inY
}
function pauseRelay(){
 if(!native)return
 asleep=true;clearTimeout(pollTimer);releaseInput()
}
function wakeRelay(){
 if(demo||document.hidden)return
 asleep=false;readNext();clearTimeout(pollTimer)
 if(flashMode&&!mode)setTimeout(()=>{if(flashMode&&!mode&&!document.hidden)flashCommand('open')},150)
 if(!readingState)pollTimer=setTimeout(poll,25)
}
document.addEventListener('visibilitychange',()=>document.hidden?pauseRelay():wakeRelay())
async function poll(){
 if(readingState||native&&(asleep||document.hidden))return
 readingState=true
 clearTimeout(pollTimer)
 try{
 if(drag&&!drag.scripted&&(!drag.el.isConnected||!drag.cap?.hasPointerCapture(drag.id)))releaseInput()
 const revision=receiptRevision,flashSequence=pcFlashSequence
 let data=await api('state',{cursor});if(removingReceipt||receiptRevision!==revision)return
 if(drag){if(drag.dest&&!data.peers.some(p=>p.online&&p.id===drag.dest)){drag.dest=null;endMotion()}return}cursor=data.cursor;identity=data.self;policy=data.mode;syncStyle(data.styleStamp)
 if(JSON.stringify(peers)!==JSON.stringify(data.peers)){peers=data.peers
 if(!peers.some(p=>p.id===pickedTarget&&p.online))pickedTarget=''
 if(!recipient()){peer=null;pickedTarget=''}
 if(flashMode)readFlash(true);else deviceUI();if(opening==='settings')settingsPeers();if(native)RelayNative.settingsPeers?.()}
 if(window.__relayFlashSync)window.__relayFlashSync(data,flashSequence)
 if(awaiting&&!data.pending.some(o=>o.id===awaiting.id)){awaiting=null;closePanel()}
 if(shownNote&&data.clip?.id!==shownNote.id){if(opening==='note')closePanel();discardNote()}
 let pending=data.pending[0]
 if(pending&&!awaiting&&!$('modal').open&&!activeChoice&&!shownNote){
 ask(pending)}
 if(data.clip&&!pending)showNote(data.clip)
 syncPlace(data.place)
 if(native&&data.inboxError&&!historyWarning){historyWarning=true;notify('未能读取本机收件记录，已保留原始数据')}
 if(native&&data.older&&!pendingOlder)pendingOlder=data.older
 if(opening==='sharedText')window.refreshShareTargets?.()
 let newOnes=data.files.filter(o=>!inbox.some(f=>f.id===o.id)).map(o=>({...o,server:data.identity})).reverse()
 if(newOnes.length){inbox=newOnes.concat(inbox);arriving(newOnes,first)}
 first=false
 }catch{if(peers.some(p=>p.online)){peers.forEach(p=>p.online=false);deviceUI()}}
 finally{
  readingState=false
  if(native){drainShares();if(pendingOlder)loadOlder()}
  if(!native||!asleep&&!document.hidden)pollTimer=setTimeout(poll,drag?850:document.hidden?2200:busy?1000:peers.some(p=>p.online)?730:1100)
 }
}
if(demo)addEventListener('message',e=>{if(e.source!==parent||!e.data?.relay)return;let d=e.data;if(d.fixtures&&Array.isArray(d.fixtures)&&!out.length&&parent!==window){add(d.fixtures.filter(f=>f instanceof File));return}if(d.simulate){
 if(!out.length)return
 if(!d.a){if(drag?.scripted)finish({pointerId:-1});return}
 if(!drag){if(mode)switchMode(0);chosen=new Set(out.slice(0,3));render();const start=innerWidth*.39;drag={id:-1,scripted:true,el:$('list').firstChild,o:out[0],x:start,sx:start,y:innerHeight*.64,touch:true};raise(drag,true)}
 if(drag.scripted){drag.x=drag.sx*(1-d.a);position(drag)}
 return
 }if(d.preview)showLight();else if(d.items)demoReceive(d.items);else{if(d.example&&!remoteCard&&d.a>.1)d.card={count:1,ext:'JPG',pixels:tile($('list').querySelector('img'))};edgeMotion(d)}})
else{
 if(native){document.documentElement.style.setProperty('--safe',RelayNative.inset()+'px');refreshScreen()}
 $('access').onclick=()=>RelayNative.allowMedia()
 startPage().finally(()=>{sharesReady=true;drainShares()})
}
