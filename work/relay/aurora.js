const limitMotion=matchMedia('(prefers-reduced-motion:reduce)').matches
let aim=0,where=.5,playingUntil=0,lastPick=-1000,fps=0
try{fps=typeof RelayNative!=='undefined'?RelayNative.frameRate():Number(localStorage.relayFPS)||0}catch{}
function sheet(w,h,paint){
 const n=document.createElement('canvas');n.width=w;n.height=h;paint?.(n.getContext('2d'));return n
}
// Both endpoints use the same edge coordinates. No viewport canvas or perpetual animation.
const contacts=['CONTACT0','CONTACT1'].map((source,i)=>{
 const el=new Image()
 el.src='data:image/png;base64,'+source
 el.alt='';el.draggable=false
 el.style.cssText='position:fixed;left:0;top:0;z-index:8;width:min(79vw,510px);height:min(144vh,280vw,1440px);opacity:0;transform-origin:left center;pointer-events:none;user-select:none'
 document.body.append(el);return el
})
const sparks=edgeSparks()
let live,releaseAt=-1000
function orient(s){side=s}
function light(a,y,receiver=false){
 const el=contacts[+receiver]
 aim=Math.max(0,Math.min(1,a));where=Math.max(0,Math.min(1,y))
 sparks(side,where,aim,receiver)
 if(!aim){
 if(live){live.burst?.cancel();live.burst=null;live.style.transition=limitMotion?'none':'opacity 145ms ease-out';live.style.opacity=0;live=null}
 return
 }
 if(live&&live!==el){live.style.opacity=0;live.burst?.cancel();live.burst=null}
 live=el
 if(el.burst){el.burst.cancel();el.burst=null}
 el.style.transition='none'
 const r=side===1?0:innerWidth
 const tx='translate3d('+r+'px,'+(innerHeight*where)+'px,0) translateY(-50%)'
 el.style.transform=tx+' scale('+(side*(.28+.72*aim))+','+(.55+.45*aim)+')'
 el.style.opacity=(.48+.52*aim)*aim*(document.documentElement.dataset.skin==='light'?.69:1)
}
function flash(y,receiver=false){
 if(limitMotion)return
 const t=performance.now()
 if(t-releaseAt<500)return
 selectedGlow(side,y)
 releaseAt=t
 light(1,y,receiver)
 sparks(side,y,0,receiver,true)
 const el=live,pose=el.style.transform
 el.style.opacity=0;aim=0
 el.burst=el.animate([{transform:pose,opacity:.95},{transform:pose+' scale(1.17,1.08)',opacity:.68,offset:.32},{transform:pose+' scale(.74,1.18)',opacity:0}],{duration:620,easing:'ease-out'})
}
function showLight(){light(1,.53,!mobile);if(!still)setTimeout(()=>light(0,.53),1250)}
function signalPick(server){
 const t=performance.now();selectedGlow(mobile?1:-1);if(t-lastPick<450)return;lastPick=t
 const m={server,side:mobile?1:-1,a:.3,y:.5,select:true}

 if(demo&&parent===window)return
 if(demo&&parent!==window)parent.postMessage({...m,side:-m.side,relay:1},'*')
 else api('hint',m).catch(()=>{})
}
let glint
function selectedGlow(s,y=.45){
 if(limitMotion)return
 glint?.remove()
 const n=glint=document.createElement('div')
 n.style.cssText='position:fixed;inset:0;z-index:9;pointer-events:none;overflow:hidden;contain:strict;transform:scaleX('+s+')'
 document.body.append(n)
 function layer(css){
 const f=document.createElement('div');f.style.cssText='position:absolute;pointer-events:none;'+css;n.append(f);return f
 }
 const flash=layer('inset:0;background:radial-gradient(ellipse 70% 49% at 0 '+(100*y)+'%,#fffdf5ed,#ffc49493 15%,#ff81c460 28%,#93b5ff26 54%,transparent 88%);box-shadow:inset 0 0 13px #fff9,inset 0 0 34px #94c2fbd6;opacity:0')
 flash.animate([{opacity:.33},{opacity:1,offset:.1},{opacity:.37,offset:.41},{opacity:0}],{duration:660})
 for(const bottom of [false,true]){
 const rail=layer((bottom?'bottom':'top')+':0;left:0;width:96%;height:clamp(55px,13vh,114px);background:radial-gradient(ellipse 48% 100% at 52% 0%,#fffafff5,transparent 33%),linear-gradient(100deg,transparent 1%,#ff799a80 17%,#ffb17f 34%,#f7d4ff 49%,#7fdfff 66%,#8a7aff77 80%,transparent);-webkit-mask-image:radial-gradient(ellipse 50% 100% at 50% 0,#000,#000b 30%,#0004 65%,transparent);opacity:0;')
 const filament=layer((bottom?'bottom':'top')+':0;left:0;width:96%;height:13px;background:radial-gradient(ellipse 42% 100% at 50% 0,#fff 0%,#fff9ecdd 8%,#ffc79891 24%,#ae94ff5e 45%,transparent 93%);opacity:0')
 const k=x=>'translate3d('+x+'%,0,0) scaleY('+(bottom?-1:1)+')'
 for(const beam of [rail,filament])beam.animate([{transform:k(-68),opacity:.1},{transform:k(-36),opacity:.96,offset:.23},{transform:k(37),opacity:.85,offset:.66},{transform:k(78),opacity:0}],{duration:735,easing:'cubic-bezier(.27,.65,.5,1)'})
 }
 for(const finish of [false,true]){
 const edge=layer((finish?'right':'left')+':0;top:0;width:clamp(54px,9vw,110px);height:100%;opacity:0;background:radial-gradient(ellipse 90% 36% at 0% 50%,#fff5dfa6,#ffb47c55 32%,#ff90d038 52%,transparent 96%),radial-gradient(ellipse 92% 38% at 0% 14%,#ac9bffc9,#55c9ff38 55%,transparent 98%),radial-gradient(ellipse 85% 30% at 0% 82%,#78ecffd9,#bc92ff54 49%,transparent);-webkit-mask-image:linear-gradient(transparent,#000 13%,#000 85%,transparent);transform-origin:center')
 const m=(dy,sc)=>'translateY('+dy+'%) scale('+(finish?-sc:sc)+',1.18)'
 edge.animate([{opacity:0,transform:m(-8,.8)},{opacity:.94,transform:m(0,1),offset:.32},{opacity:0,transform:m(8,1.12)}],{delay:finish?280:0,duration:600})
 }
 const end=layer('inset:0;background:radial-gradient(ellipse 24% 76% at 103% '+(100*y)+'%,#fffaee,#a8e4ffa6 18%,#c893ff66 41%,transparent);opacity:0')
 end.animate([{opacity:0},{opacity:.82,offset:.35},{opacity:0}],{delay:365,duration:520}).onfinish=()=>{n.remove();if(glint===n)glint=null}
}
// The light and blur travel together. The lifted card stays in focus above the lens.
const domeArt=['BLOOM_MAP','LENS_MAP'].map(src=>{
 const img=new Image();img.src='data:image/png;base64,'+src
 img.decode?.().catch(()=>{});return 'url("'+img.src+'")'
})
// Load one density tier after first paint. Until it is decoded the tiny, inline
// material is usable, including on an older WebView without local interception.
let tier=0,textureRevision=0,decodedTier=0
const materialRefs=[null,null,null,null]
async function readLayer(key,index,limit){
 const img=new Image()
 img.decoding='async'
 try{
  img.src='materials/'+key
  await img.decode()
 }catch(err){
  if(typeof RelayNative==='undefined')throw err
  // Network loading stays disabled. Some WebViews block even intercepted resources.
  const result=await nativeCall('material',{id:key})
  if(!result.png)throw Error('材质读取失败')
  img.src='data:image/png;base64,'+result.png
  await img.decode()
 }
 const w=index<2?Math.round(limit*.79):limit
 if(img.naturalWidth!==w||img.naturalHeight!==(index<2?2*w:limit))throw Error('材质分辨率不符')
 return img
}
function loadMaterials(){
 const short=Math.ceil(Math.min(innerWidth,innerHeight)*(devicePixelRatio||1))
 const edge=Math.min(1440,displayInfo.edge||short)
 const target=[720,1080,1220,1440].find(n=>n>=edge)||1440
 if(target===tier||document.hidden)return
 if(drag){queueMaterials();return}
 const sequence=++textureRevision
 tier=target
 const directory=target+'-'
 const task=async()=>{
  for(const [index,asset] of ['contact0','contact1','bloom','lens'].entries()){
   if(sequence!==textureRevision)return
   if(document.hidden||drag){tier=0;if(!document.hidden)queueMaterials();return}
   try{
    const img=await readLayer(directory+asset+'.png',index,target)
    if(sequence!==textureRevision)return
    materialRefs[index]=img
    if(index<2)contacts[index].src=img.src
    else domeArt[index-2]='url("'+img.src+'")'
   }catch{tier=0;return}
  }
  decodedTier=target;prepareLift()
  if(typeof RelayNative!=='undefined')RelayNative.materialReady?.(decodedTier)
 }
 if(window.requestIdleCallback)requestIdleCallback(task,{timeout:1200});else setTimeout(task,250)
}
let textureTimer
function queueMaterials(){
 clearTimeout(textureTimer)
 textureTimer=setTimeout(loadMaterials,210)
}
addEventListener('resize',queueMaterials,{passive:true})
document.addEventListener('visibilitychange',()=>{if(!document.hidden)queueMaterials()})
queueMaterials()
let ripple,pressure=[]
function liftPulse(x,y){
 if(limitMotion)return
 ripple?.remove()
 for(const a of pressure)a.cancel()
 pressure=[]
 const span=Math.min(mobile?690:1130,Math.hypot(innerWidth,innerHeight)*.93)
 const nativeWave=mobile&&typeof RelayNative!=='undefined'&&RelayNative.bubble?.(x/innerWidth,y/innerHeight,span/innerWidth,document.documentElement.dataset.skin==='light')
 const n=ripple=nativeWave?null:document.createElement(mobile?'img':'div')
 if(!nativeWave){
 n.className='relay-wave';n.setAttribute('aria-hidden','true')
 n.style.cssText='pointer-events:none;position:fixed;z-index:9;opacity:0;left:'+x+'px;top:'+y+'px;width:'+span+'px;height:'+span+'px;will-change:transform,opacity;contain:strict'
 const light=document.documentElement.dataset.skin==='light'
 if(mobile){
  // One uploaded texture. The moving neighbours supply displacement without a
  // full-viewport blur, mask and filter pass on each frame of the expansion.
  n.src=materialRefs[2]?.src||domeArt[0].slice(5,-2)
  n.alt='';n.draggable=false
  n.style.objectFit='fill'
  measureMotion(830)
 }else{
  n.style.webkitMaskImage=domeArt[1]
  n.style.webkitMaskSize='100% 100%'
  n.style.backdropFilter='blur('+(glassChoice==='standard'?15:9)+'px) saturate(1.18) brightness('+(light?.94:1.08)+')'
  n.style.backgroundImage=domeArt[0];n.style.backgroundSize='100% 100%'
  if(light)n.style.filter='saturate(1.38) brightness(.96)'
 }
 }
 // Shift only the visible neighbours, without disturbing pointer capture or the drag transforms.
 const near=[]
 const neighbours=[...Array.from(visibleCards,e=>e.classList.contains('lift')?null:e.firstChild),...document.querySelectorAll('#devices .machine>div,#choose,#pick,.row h2,header h1')]
 for(const el of neighbours){
  if(!el)continue
  const r=el.getBoundingClientRect()
  if(!r.width||r.bottom<0||r.top>=innerHeight||r.left>=innerWidth||r.right<0)continue
  const dx=r.left+r.width*.5-x,dy=r.top+r.height*.5-y,d=Math.hypot(dx,dy)
  if(d>42&&d<span*.62)near.push({el,dx,dy,d})
 }
 for(const {el,dx,dy,d} of near.sort((a,b)=>a.d-b.d).slice(0,mobile?5:14)){
  const k=(mobile?4.4:5.2)*(1-.8*d/span)/d
  pressure.push(el.animate([{translate:'0px 0px',scale:1},{translate:((dx-dy*.26)*k)+'px '+((dy+dx*.26)*k)+'px',scale:1.028,offset:.42},{translate:'0px 0px',scale:1}],{duration:340,delay:Math.max(0,1050*d/span-122),easing:'ease-in-out'}))
 }
 if(nativeWave)return
 document.body.append(n)
 const pose=(angle,a,b)=>'translate(-50%,-50%) rotate('+angle+'deg) scale('+a+','+b+')'
 n.animate([
  {transform:pose(-62,.105,.088),opacity:.08},
  {transform:pose(-50,.32,.27),opacity:.78,offset:.13},
  {transform:pose(-19,.67,.625),opacity:.97,offset:.29},
  {transform:pose(4,.99,1.035),opacity:.84,offset:.46},
  {transform:pose(20,1.34,1.39),opacity:.48,offset:.67},
  {transform:pose(34,1.72,1.78),opacity:0}
 ],{duration:830,easing:'linear'}).onfinish=()=>{n.remove();if(ripple===n){ripple=null;pressure=[]}}
}
