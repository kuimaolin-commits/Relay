let liftFrame,followers=[],stamp=0
function proximity(x,start){
 const left=x<innerWidth/2,dist=left?x:innerWidth-x
 const reach=Math.min(left?start:innerWidth-start,innerWidth*.46,510)
 const t=Math.min(1,Math.max(0,(reach-dist)/Math.max(1,reach-15)))
 return t*(1.7-.7*t)
}
function dragDraw(t){
 liftFrame=0
 if(!drag?.raised)return
 if(fps&&stamp&&t-stamp<1000/fps-1.5&&drag.pending&&!mobile){liftFrame=requestAnimationFrame(dragDraw);return}
 let d=drag,dt=Math.min(55,t-stamp||16);stamp=t
 if(d.pending){d.pending=false;position(d)}
 let x=d.cx,y=d.cy,moving=false
 for(let [i,f] of followers.entries()){
 const p=limitMotion||still?1:Math.min(1,Math.max(0,(t-f.start)/335)),k=1-Math.exp(-dt/43)
 f.tx+=(x-6-f.tx)*k;f.ty+=(y+5-f.ty)*k
 if(p<1||Math.abs(x-6-f.tx)+Math.abs(y+5-f.ty)>.12)moving=true
 const ease=1-(1-p)**3
 x=f.ox+(f.tx-f.ox)*ease;y=f.oy+(f.ty-f.oy)*ease-24*Math.sin(p*Math.PI)
 f.node.style.transform='translate3d('+x+'px,'+y+'px,0) translate(-50%,-50%) rotate('+((-7-i*6+d.tilt*.48)*ease)+'deg) scale('+(1-.13*Math.sin(p*Math.PI))+')'
 if(f.node.front)distortion(f.node,d.strength,d.cut)
 }
 if(d.badge)d.badge.style.visibility=d.cut>=(d.side===1?.895:.105)?'hidden':'visible'
 if(d.badge)d.badge.style.transform='translate('+(d.cx+cardWidth()*.36)+'px,'+(d.cy-cardWidth()*.42)+'px)'
 if(!still&&moving&&drag===d)liftFrame=requestAnimationFrame(dragDraw)
}
function position(d){
 let s=d.x<innerWidth/2?1:-1,dist=s===1?d.x:innerWidth-d.x
 let strength=proximity(d.x,d.sx)
 const width=cardWidth(),stationary=!still&&!d.scripted&&!d.moved
 const centerDist=stationary?Math.max(dist,width/2+3):dist-width*.56*Math.pow(Math.max(0,1-dist/(width*.266)),2)
 d.cx=s===1?centerDist:innerWidth-centerDist;d.cy=Math.max(12,d.y-(d.touch?width*.49:24));d.side=s;d.near=centerDist<width*.46
 if(d.touch&&d.moved&&d.dest&&d.near&&!d.cuedEdge&&recipient(d.dest)){d.cuedEdge=true;touchCue('edge')}
 d.cut=.5-centerDist/width
 strength=d.strength=stationary?0:Math.max(strength,Math.min(1,Math.max(0,1-centerDist/(width*.74))));d.tilt=-s*8*strength
 if(!still&&!stationary&&(strength>.001||motion||aim)){orient(s);light(strength,d.cy/innerHeight);emit(strength,d.cy/innerHeight,s)}
 ghostAt(d.cx,d.cy,d.o,strength)
}
function raise(d,effect){
 if(d!==drag||d.raised||!d.o)return
 clearTimeout(d.delay);d.raised=d.el.skip=true;d.el.classList.add('lift')
 if(!chosen.has(d.o)){chosen.add(d.o);d.el.classList.add('on');d.el.lastChild.hidden=false;d.el.firstChild.setAttribute('aria-pressed','true');update()}
 d.dest=recipient()?.id;d.batch=[d.o,...[...chosen].filter(o=>o!==d.o)]
 const r=(d.el.querySelector('.art')||d.el).getBoundingClientRect(),ox=r.left+r.width/2,oy=r.top+r.height/2
 if(!still)liftPulse(ox,oy)
 if(d.touch&&!d.scripted)touchCue('lift')
 position(d)
 if(d.batch.length>1){
 const viewport=scrollPort().getBoundingClientRect(),group=d.batch.slice(1,7).map(o=>({o,r:o.el?.querySelector('.art')?.getBoundingClientRect()}))
 const start=performance.now()
 for(let [i,{o,r}] of group.entries()){
 const node=document.createElement('div');node.className='trail';node.style.zIndex=8
 putGlass(node,cacheTile(o,true))
 if(!node.front){const img=o.el?.querySelector('img');if(img)node.append(img.cloneNode())}
 document.body.insertBefore(node,followers.at(-1)?.node||ghost)
 const origin=r&&r.y+r.height/2>viewport.top&&r.y+r.height/2<viewport.bottom
 followers.push({ox:origin?r.x+r.width/2:ox,oy:origin?r.y+r.height/2:oy,tx:d.cx,ty:d.cy,start:start+28*i,node})
 }
 d.badge=document.createElement('span');d.badge.id='badge';d.badge.textContent=d.batch.length;document.body.append(d.badge)}
 dragDraw(performance.now())
 if(!still&&effect&&!limitMotion){
 const at=(x,y,k)=>'translate3d('+x+'px,'+y+'px,0) translate(-50%,-50%) scale('+k+')'
 d.liftAnim=ghost.animate([{transform:at(ox,oy,.91),opacity:.62},{transform:at(d.cx,d.cy,1.04),offset:.76},{transform:at(d.cx,d.cy,1),opacity:1}],{duration:290,easing:'ease-out'})}
}
let coastFrame=0,spring=null,bentPort=null
function stopCoast(){
 cancelAnimationFrame(coastFrame);coastFrame=0
 spring?.cancel();spring=null
 if(bentPort)bentPort.style.transform=''
 bentPort=null
}
function recoil(port,y){
 if(limitMotion||!y)return
 port.style.transform=''
 bentPort=null
 spring=port.animate([{transform:'translate3d(0,'+y+'px,0)'},{transform:'translate3d(0,'+(-.055*y)+'px,0)',offset:.71},{transform:'none'}],{duration:340,easing:'cubic-bezier(.21,.66,.33,1)'})
}
function panList(d,t){
 const port=d.port,dt=Math.max(4,t-d.sample),dy=d.lastY-d.y
 const alpha=dt>90?1:1-Math.exp(-dt/34)
 d.speed+=(Math.min(3,Math.max(-3,dy/dt))-d.speed)*alpha;d.sample=t;d.lastY=d.y
 const target=d.scroll+d.sy-d.y,max=port.scrollHeight-port.clientHeight
 port.scrollTop=target
 const over=target-Math.max(0,Math.min(max,target))
 d.rubber=limitMotion?0:-Math.sign(over)*38*(1-Math.exp(-Math.abs(over)/115))
 bentPort=port;port.style.transform=d.rubber?'translate3d(0,'+d.rubber+'px,0)':''
}
function glide(d,t){
 if(d.rubber){recoil(d.port,d.rubber);return}
 if(limitMotion||t-d.sample>90||!d.speed)return
 let v=d.speed,port=d.port,pos=port.scrollTop,last=performance.now()
 function step(now){
 if(port!==scrollPort()||drag||document.hidden)return
 const dt=Math.max(0,Math.min(36,now-last)),decay=Math.exp(-dt/310)
 last=now;pos+=v*310*(1-decay);v*=decay
 const max=port.scrollHeight-port.clientHeight
 port.scrollTop=pos
 if(pos<0||pos>max){
 const dip=Math.sign(-v)*Math.min(26,Math.abs(v)*13)
 spring=port.animate([{transform:'none'},{transform:'translateY('+dip+'px)',offset:.25},{transform:'none'}],{duration:320,easing:'ease-out'})
 }else if(Math.abs(v)>.023)coastFrame=requestAnimationFrame(step)
 }
 coastFrame=requestAnimationFrame(step)
}
// Android can hand a gesture to navigation or the lock screen without delivering its end.
function releaseInput(){
 stopCoast()
 const d=drag
 if(d){
  d.pending=false
  finish({pointerId:d.id,type:'pointercancel'})
  if(d.cap?.hasPointerCapture?.(d.id))d.cap.releasePointerCapture(d.id)
 }
 stopExternal()
}
function resumeInput(){
 releaseInput()
 if(movingPage)finishSlide()
 if(typeof tab!=='undefined')tab?.refresh()
}
window.addEventListener('pointerdown',e=>{
 if(e.isPrimary&&drag&&!drag.scripted)releaseInput()
},true)
window.addEventListener('pagehide',releaseInput)
document.addEventListener('visibilitychange',()=>document.hidden?releaseInput():resumeInput())
for(const event of ['touchend','touchcancel'])window.addEventListener(event,e=>{
 const d=drag
 if(!e.touches.length&&d?.touch)setTimeout(()=>{if(drag===d)releaseInput()},60)
},{capture:true,passive:true})
$('pageStack').addEventListener('pointerdown',stopCoast,true)
$('pageStack').addEventListener('wheel',stopCoast,{passive:true})
for(const list of [$('list'),$('inList')])list.addEventListener('pointerdown',e=>{
 if(drag||e.pointerType==='mouse'||e.button||!e.isPrimary)return
 const el=e.target.closest('.file')||list
 begin(e,el,null)
})
function begin(e,el,o){
 if(e.button||drag||busy&&o||e.isPrimary===false||e.target.closest('.receiptMore'))return
 el.skip=false
 const cap=e.target.closest('button')||el
 try{cap.setPointerCapture(e.pointerId)}catch{return}
 let d=drag={id:e.pointerId,el,cap,o,x:e.clientX,y:e.clientY,sx:e.clientX,sy:e.clientY,port:scrollPort(),scroll:scrollPort().scrollTop,speed:0,lastY:e.clientY,sample:e.timeStamp,touch:e.pointerType!=='mouse'}
 if(!o){
  if(el.received&&canManageInbox()&&!e.target.closest('.receiptMore'))d.delay=setTimeout(()=>{
   if(drag!==d||d.scrollOnly)return
   startSweep(d)
  },390)
  return
 }
 if(!busy){prime(d.o,false);for(const item of [...chosen].slice(0,7))if(item!==o)prime(item,true)}
 d.delay=setTimeout(()=>raise(d,true),320)
}
addEventListener('pointermove',e=>{let d=drag;if(d?.id!==e.pointerId)return
 d.x=e.clientX;d.y=e.clientY;let dx=Math.abs(d.x-d.sx),dy=Math.abs(d.y-d.sy)
 if(!d.sweep&&d.el.received&&selectingInbox&&!d.scrollOnly&&Math.max(dx,dy)>=9)startSweep(d)
 if(d.sweep){
  if(!d.sweep.raf)d.sweep.raf=requestAnimationFrame(t=>sweepFrame(d,t))
  return
 }
 if(!d.raised){if(!d.scrollOnly&&Math.max(dx,dy)<9)return
 if(!d.o||d.scrollOnly||d.touch&&dy>dx){clearTimeout(d.delay);d.scrollOnly=d.el.skip=true;panList(d,e.timeStamp);return}
 d.moved=true;raise(d,false)}
 if(dx+dy>8){d.moved=true;d.liftAnim?.cancel()}
 if(!d.moved)return
 d.pending=true;if(!liftFrame)liftFrame=requestAnimationFrame(dragDraw)})
function returnCards(d,sources=[],missing=false){
 if(missing)notify(peers.some(p=>p.online)?'未选择在线设备，文件已放回':'没有在线设备，文件已放回')
 if(limitMotion||document.hidden||mode||!d.batch?.length)return
 const width=cardWidth(),br=scrollPort().getBoundingClientRect()
 const shots=[]
 // Read all positions before touching styles. Offscreen destinations travel through
 // the corresponding edge of the viewport, never to the nearby-devices row.
 for(const [i,o] of d.batch.entries()){
  const art=o.el?.querySelector('.art')
  if(!art?.isConnected)continue
  const r=art.getBoundingClientRect(),src=sources[i]
  if(!r.width||!src&&(r.bottom<br.top||r.top>br.bottom))continue
  const endX=r.x+r.width/2,endY=r.y+r.height/2
  shots.push({i,art,r,endX,endY,from:src?.style.transform,src:art.querySelector('img')?.src})
 }
 const position=(x,y,k,angle=0)=>'translate3d('+x+'px,'+y+'px,0) translate(-50%,-50%) rotate('+angle+'deg) scale('+k+')'
 const group=document.createDocumentFragment()
 for(const {i,art,r,endX,endY,from,src} of shots){
  const img=new Image();img.className='returnTile';img.alt='';img.src=src||iconTile(extOf(d.batch[i].file));group.append(img)
  const delay=Math.min(i,7)*17,scale=r.width/width
  const x=d.cx||0,y=d.cy||innerHeight*.52,dx=Math.max(-12,Math.min(12,(endX-x)*.042)),dy=Math.max(-12,Math.min(12,(endY-y)*.045))
  const anim=img.animate([
   {transform:from||position(x,y,1,d.tilt||0),opacity:1,easing:'cubic-bezier(.17,.64,.34,1)'},
   {transform:position(endX+dx,endY+dy,scale*1.035),opacity:1,offset:.73,easing:'ease-out'},
   {transform:position(endX,endY,scale),opacity:0}],{duration:415,delay,fill:'both'})
  anim.onfinish=anim.oncancel=()=>img.remove()
  art.animate([{opacity:.32},{opacity:.32,offset:.65},{opacity:1}],{duration:415+delay})
  setTimeout(()=>img.remove(),770)
 }
 document.body.append(group)
}
function finish(e){let d=drag;if(!d||d.id!==e.pointerId)return
 if(d.raised&&d.pending&&e.type==='pointerup')position(d)
 if(d.sweep){
  cancelAnimationFrame(d.sweep.raf)
  if(e.type==='pointerup'&&Math.hypot(d.sx-d.x,d.sy-d.y)>7){
   sweepFrame(d,performance.now());cancelAnimationFrame(d.sweep.raf)
  }
 }
 drag=null;clearTimeout(d.delay);if(thumbJobs.size)queueMicrotask(readNext)
 if(d.scrollOnly){if(e.type==='pointerup')glide(d,e.timeStamp);else stopCoast();return}
 if(!d.raised)return
 const edge=e.type==='pointerup'&&d.near&&Math.abs(d.x-d.sx)>12
 const ready=edge&&d.dest&&d.dest===peer&&recipient(d.dest)
 if(!ready&&e.type==='pointerup')returnCards(d,[ghost,...followers.map(f=>f.node)],edge)
 d.liftAnim?.cancel();d.el.classList.remove('lift');d.badge?.remove();cancelAnimationFrame(liftFrame);liftFrame=0;followers.forEach(f=>f.node.remove());followers=[];clearGhost();light(0,where)
 endMotion()
 if(ready)send(d.batch,d.cy/innerHeight,d.side,{target:d.dest,gesture:d})
}
for(let ev of ['pointerup','lostpointercapture','pointercancel'])addEventListener(ev,finish,true)
addEventListener('blur',releaseInput)

// Some Android WebViews deliver a touch down/up pair but drop the synthetic click.
// Never infer a send, permission, trust or confirmation from a missing click.
if(mobile){
 let tap=null,pendingTap=null
 const cancelTap=()=>{tap=null;pendingTap=null}
 const match=e=>e.target.closest?.('#settings,#inSettings,#refresh,#inRefresh,#more,#inMore,#inDone,#close,.file .art,.file .caption,#choose,#clipboard,.receiptMore')
 addEventListener('pointerdown',e=>{
  cancelTap()
  if(e.pointerType!=='touch'||!e.isPrimary)return
  const el=match(e);if(!el)return
  tap={el,x:e.clientX,y:e.clientY,id:e.pointerId,time:e.timeStamp}
 },true)
 addEventListener('pointermove',e=>{
  if(tap&&tap.id===e.pointerId&&Math.hypot(e.clientX-tap.x,e.clientY-tap.y)>8)tap=null
 },true)
 addEventListener('pointercancel',cancelTap,true)
 addEventListener('click',e=>{
  const t=pendingTap
  if(!t||match(e)!==t.el||!e.isTrusted)return
  pendingTap=null
  if(t.used&&e.detail){e.stopImmediatePropagation();e.preventDefault()}
 },true)
 addEventListener('pointerup',e=>{
  const t=tap;tap=null
  if(!t||t.id!==e.pointerId||t.el!==match(e)||t.el.closest(".file")?.skip||e.timeStamp-t.time>300||Math.hypot(e.clientX-t.x,e.clientY-t.y)>8)return
  pendingTap=t
  setTimeout(()=>{
   if(pendingTap!==t||drag||document.hidden||!t.el.isConnected||t.el.disabled||t.el.closest(".file")?.skip)return
   if(!t.el.contains(document.elementFromPoint(t.x,t.y)))return
   t.used=true;t.el.click()
   setTimeout(()=>{if(pendingTap===t)pendingTap=null},460)
  },100)
 },true)
 addEventListener('blur',cancelTap)
 document.addEventListener('visibilitychange',cancelTap)
}
let externalDrag=false,leaveTimer
function stopExternal(){clearTimeout(leaveTimer);if(!externalDrag)return;externalDrag=false;endMotion();light(0,where)}
function enterExternal(e){
 clearTimeout(leaveTimer)
 if(busy||drag||externalDrag||!Array.from(e.dataTransfer?.types||[]).includes('Files'))return
 externalDrag=true;liftPulse(Math.min(innerWidth-4,Math.max(4,e.clientX)),Math.min(innerHeight-4,Math.max(4,e.clientY)))
}
addEventListener('dragenter',enterExternal)
addEventListener('dragover',e=>{e.preventDefault();if(busy||drag)return;enterExternal(e);let s=e.clientX<innerWidth/2?1:-1;orient(s);light(proximity(e.clientX,innerWidth/2),e.clientY/innerHeight);emit(aim,where,s)})
addEventListener('dragleave',e=>{if(externalDrag&&!e.relatedTarget){clearTimeout(leaveTimer);leaveTimer=setTimeout(stopExternal,80)}})
addEventListener('dragend',stopExternal)
addEventListener('drop',e=>{clearTimeout(leaveTimer);externalDrag=false;e.preventDefault();if(busy)return;endMotion();light(0,where);if(add(e.dataTransfer.files)&&Math.min(e.clientX,innerWidth-e.clientX)<innerWidth*.085)send([...chosen],e.clientY/innerHeight,e.clientX<innerWidth/2?1:-1)})
if(still)setTimeout(()=>{if(!out.length)return;if(mobile){let d=drag={el:$('list').firstChild,o:out[0],x:cardWidth()/8,sx:innerWidth*.43,y:innerHeight*.525+cardWidth()*.49,touch:true};raise(d,true);}else{renderEdgeCard({card:{count:6,pixels:tile($('list').querySelector('img'))},side:-1,a:1,y:.5313,cut:.5324,tilt:-8});}},400)

