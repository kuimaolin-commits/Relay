let ghost
const warmed=new Map(),projections=new Map()
function refract(image,low=false){
 const W=low?108:Math.max(144,Math.min(544,Math.ceil(materialWidth(144)/8)*8)),H=W*.75,src=sheet(W,H),s=src.getContext('2d',{willReadFrequently:true})
 const iw=image.naturalWidth||image.width,ih=image.naturalHeight||image.height
 if(!iw||!ih)return null
 const k=Math.max(W/iw,H/ih)
 s.drawImage(image,(W-iw*k)/2,(H-ih*k)/2,iw*k,ih*k)
 const input=s.getImageData(0,0,W,H).data,bent=sheet(W,H),out=bent.getContext('2d',{willReadFrequently:true}),pix=out.createImageData(W,H),dest=pix.data
 let map=projections.get(W)
 if(!map){
 const indices=new Uint32Array(W*H*4)
 for(let y=0;y<H;y++){
 const dy=(2*y+1)/H-1,bow=(1-dy*dy)**2
 for(let x=0;x<W;x++){
 const dx=(2*x+1)/W-1,drop=.18*bow*dx*dx,rim=Math.max(0,(Math.max(Math.abs(dx)+drop,Math.abs(dy))-.69)/.31)
 const u=(dx*(1+drop)-.12*dx*rim*rim)*.5+.5
 const v=.5+dy*(.5+.16*(1-dx*dx))-.018*dy*rim
 const spread=.018+.037*rim+.048*dx*dx
 const a=(y*W+x)*4
 for(let j=-1;j<=1;j++){
 let U=Math.min(W-1,Math.max(0,Math.floor(W*(u+j*spread))))
 let V=Math.min(H-1,Math.max(0,Math.floor(H*(v+j*dy*spread*.76))))
 indices[a+j+1]=(V*W+U)*4+j+1
 }
 indices[a+3]=Math.round(Math.min(46,rim*rim*20))
 }}
 if(projections.size>=4)projections.delete(projections.keys().next().value);projections.set(W,map=indices)
 }
 for(let i=0;i<dest.length;i+=4){const v=map[i+3];dest[i]=input[map[i]]+v;dest[i+1]=input[map[i+1]]+v;dest[i+2]=input[map[i+2]]+v;dest[i+3]=255}
 out.putImageData(pix,0,0)
 return {src,bent}
}
function cacheTile(o,low=false){
 const image=o.el?.querySelector('img')
 if(!image?.naturalWidth)return
 let c=warmed.get(o)
 if(!c||c.url!==image.src||c.low&&!low){
 const tex=refract(image,low)
 if(!tex)return
 c={...tex,url:image.src,low};warmed.delete(o);warmed.set(o,c);if(warmed.size>8)warmed.delete(warmed.keys().next().value)
 }
 return c
}
function prime(o,low){
 const run=()=>{if(!document.hidden&&!drag?.raised&&o.el&&((chosen.size<=7&&chosen.has(o))||drag?.o===o))cacheTile(o,low&&o!==out[0])}
 if(window.requestIdleCallback)requestIdleCallback(run,{timeout:270});else setTimeout(run,30)
}
// Warm the projection tables and first cover after the first paint, away from pointer input.
function warmCover(){
 if(drag||document.hidden||mode||busy)return
 const o=out[0]
 if(o?.el?.querySelector('img')?.naturalWidth)cacheTile(o)
}
if(window.requestIdleCallback)requestIdleCallback(warmCover,{timeout:800});else setTimeout(warmCover,420)
// The first long press used to compile the image and rounded-card draw paths
// while the finger was already down. Exercise them once, clipped to two pixels,
// after an actual thumbnail has decoded. Never insert a placeholder list item.
let primedLayers=false,warmQueued=false
function prepareLift(){
 if(!mobile||limitMotion||warmQueued||primedLayers||document.hidden)return
 warmQueued=true
 const go=()=>{
  warmQueued=false
  if(document.hidden||busy||drag||mode||!materialRefs[2]||primedLayers)return
  const cell=Array.from(visibleCards).find(v=>v.isConnected&&v.entry&&v.querySelector('img')?.naturalWidth)
  if(!cell)return
  const tex=cacheTile(cell.entry,false)
  if(!tex||drag)return
  primedLayers=true
  const stage=document.createElement('div')
  stage.inert=true;stage.setAttribute('aria-hidden','true')
  stage.style.cssText='position:fixed;top:0;left:0;width:2px;height:2px;pointer-events:none;overflow:hidden;contain:strict;opacity:.005;z-index:1'
  const img=materialRefs[2].cloneNode()
  img.style.cssText='width:min(690px,170vw);transform:translate3d(-45%,-45%,0) rotate(-16deg) scale(.79);will-change:transform,opacity;pointer-events:none'
  const rim=document.createElement('div')
  rim.className='trail';rim.style.cssText='transform:translate3d(-45%,-45%,0) rotate(-7deg);pointer-events:none'
  putGlass(rim,tex)
  if(typeof RelayNative==='undefined')stage.append(img)
  stage.append(rim);document.body.append(stage)
  let n=0
  function retire(){
   if(drag||document.hidden||++n>4){stage.remove();return}
   img.style.opacity=.72+n*.04
   requestAnimationFrame(retire)
  }
  requestAnimationFrame(retire)
  setTimeout(()=>stage.remove(),380)
 }
 if(window.requestIdleCallback)requestIdleCallback(go,{timeout:750});else setTimeout(go,90)
}
function putGlass(n,c){
 if(!c)return
 n.replaceChildren(c.src,c.bent)
 n.front=c.bent;n.classList.add('optic')
}
function ghostAt(x,y,o,intensity){
 if(!ghost){
 ghost=document.createElement('div');ghost.id='ghost'
 putGlass(ghost,cacheTile(o))
 if(!ghost.front){let img=o.el?.querySelector('img')?.cloneNode();if(img)ghost.append(img)}
 document.body.append(ghost)
 }
 ghost.style.transform='translate3d('+x+'px,'+y+'px,0) translate(-50%,-50%) '+cardShape(drag?.cut,drag?.tilt)
 distortion(ghost,intensity,drag?.cut)
}
function distortion(el,a,cut){
 if(!el.front)return
 const seam=Math.sin(Math.PI*Math.max(0,Math.min(1,cut??0)))
 const tension=Math.min(1,.44*a*a+.56*seam)
 const alpha=Math.round(48*Math.min(1,.74*a*a+.52*seam))
 if(el.alpha!==alpha){el.front.style.opacity=alpha/48;el.alpha=alpha}
 const step=Math.round(12*tension)
 if(el.step===step)return
 el.step=step
 if(!step){el.style.clipPath='none';return}
 const R=cardWidth()/128,v=step/12
 // Pinch the flat sides inward. The radius stays rounded at all four corners.
 const p=n=>+(n*R).toFixed(1),D=p(13*v),V=p(24*v)
 el.style.clipPath='path("M '+p(16)+' 0 Q '+p(64)+' '+V+' '+p(112)+' 0 Q '+p(128)+' 0 '+p(128)+' '+p(16)+' Q '+(p(128)-D)+' '+p(48)+' '+p(128)+' '+p(80)+' Q '+p(128)+' '+p(96)+' '+p(112)+' '+p(96)+' Q '+p(64)+' '+(p(96)-V)+' '+p(16)+' '+p(96)+' Q 0 '+p(96)+' 0 '+p(80)+' Q '+D+' '+p(48)+' 0 '+p(16)+' Q 0 0 '+p(16)+' 0 Z")'
}
function clearGhost(){ghost?.remove();ghost=null}
const q=window.QyinGlass
function refreshGlass(){
 if(!tab||movingPage||document.hidden||window.relayGlassFrame)return
 window.relayGlassFrame=requestAnimationFrame(()=>{
  window.relayGlassFrame=0
  tab?.reposition?.()
 })
}
let glassChoice='extreme'
try{if((typeof RelayNative!=='undefined'?RelayNative.glassStyle?.():localStorage.getItem('relayGlass'))==='standard')glassChoice='standard'}catch{}
function glassParams(){
 // Standard uses the system's Gaussian backdrop. Extreme renders the refractive pass.
 return glassChoice==='standard'?
  {quality:'light',clarity:.24,material:.84,frost:.98,opacity:.47,dispersion:0,refraction:0,shine:.63}:
  {quality:'high',clarity:.94,material:.17,frost:.72,opacity:.15,dispersion:.9,refraction:1,shine:1}
}
function setGlass(choice,save=true){
 glassChoice=choice==='standard'?'standard':'extreme'
 document.documentElement.dataset.glass=glassChoice
 if(save)try{
  if(typeof RelayNative!=='undefined')RelayNative.setGlassStyle?.(glassChoice)
  else localStorage.setItem('relayGlass',glassChoice)
 }catch{}
 tab?.update?.(glassParams())
 refreshGlass()
}
setGlass(glassChoice,false)
function glass(){
 const sample=(c,r)=>{
  const bright=document.documentElement.dataset.skin==='light'
  c.fillStyle=bright?'#f7f8fb':innerWidth<=680?'#09090a':'#1b1b1d'
  c.fillRect(r.left,r.top,r.width,r.height)
  const top=pageFeed().getBoundingClientRect().top
  c.save();c.beginPath();c.rect(r.left,top,r.width,innerHeight-top);c.clip()
  function round(b,rad,color){
   c.beginPath();c.roundRect(b.left,b.top,b.width,b.height,rad)
   c.fillStyle=color;c.fill()
  }
  // The observer bounds the work to the viewport, not all 256 rows.
  for(const el of visibleCards){
   if(el.received!==!!mode)continue
   const b=el.getBoundingClientRect()
   if(b.top>=r.top+r.height||b.bottom<=r.top||b.right<=r.left||b.left>=r.left+r.width)continue
   const chosen=el.classList.contains('on')
   round(b,18,bright?(chosen?'#e5efff':'#fff'):(chosen?'#152443':'#1b1b1e'))
   const art=el.firstChild,box=art.getBoundingClientRect(),img=art.querySelector('img')
   if(box.bottom>r.top&&box.top<r.top+r.height){
    c.save();round(box,12,bright?'#dfe5ec':'#36363b');c.clip()
    if(img?.naturalWidth&&!img.hidden){
     const z=Math.max(box.width/img.naturalWidth,box.height/img.naturalHeight),w=img.naturalWidth*z,h=img.naturalHeight*z
     c.drawImage(img,box.x+(box.width-w)/2,box.y+(box.height-h)/2,w,h)
    }
    c.restore()
   }
   const caption=el.querySelector('.caption')
   for(const text of caption.children){
    const t=text.getBoundingClientRect()
    if(t.bottom<=r.top||t.top>=r.top+r.height)continue
    const st=getComputedStyle(text);c.save();c.beginPath();c.rect(t.x,t.y,t.width,t.height);c.clip()
    c.fillStyle=st.color;c.font=st.fontWeight+' '+st.fontSize+' '+st.fontFamily;c.textBaseline='middle';c.fillText(text.textContent,t.x,t.y+t.height*.5);c.restore()
   }
  }
  c.restore()
 }
 const opt={backdrop:sample,...glassParams(),reflection:'soft',thickness:1.15}
 if(innerWidth<=680)tab=q.tabs($('phoneTabs'),{...opt,accent:'var(--tab-ink,#fff)',inset:3,tabMode:'smooth',getSelected:()=>mode,onSelect:i=>switchMode(i),follow:1.32,stretch:1.62,release:.79,keyboard:true})
 if(tab&&typeof RelayNative!=='undefined'){
  // Let the compositor animate the glass over moving pages. The refractive
  // source still updates at rest, while scrolling and on a held tab drag.
  const paint=tab.paint
  tab.paint=()=>{
   if(!movingPage){paint();return}
   const cfg=tab.cfg,original=cfg.quality
   cfg.quality='light'
   try{paint()}finally{cfg.quality=original}
  }
 }
}
glass()
if(still)showLight()



