// One clipped layer at the contact point. Coordinates are in CSS pixels.
function edgeSparks(){
 const canvas=$('fx'),ctx=canvas.getContext('2d',{alpha:true})
 const width=mobile?180:260,height=mobile?386:480,ratio=materialDpr()
 const count=mobile?52:82,particles=Array.from({length:count},()=>({life:0}))
 canvas.width=Math.round(width*ratio);canvas.height=Math.round(height*ratio)
 canvas.style.cssText='position:fixed;inset:0 auto auto 0;z-index:9;pointer-events:none;transform-origin:0 50%;width:'+width+'px;height:'+height+'px;display:none;mix-blend-mode:normal'
 ctx.setTransform(ratio,0,0,ratio,0,0)
 const colors=['#ff846b','#ffb054','#ff669e','#ab88ff','#45cdff','#83efff']
 const haze=colors.concat(colors).map((color,index)=>sheet(36,36,c=>{
  const g=c.createRadialGradient(18,18,0,18,18,18)
  g.addColorStop(0,index<6?'#ffffff':color);g.addColorStop(.16,index<6?'#fff7edec':color+'ee');g.addColorStop(.25,color+'89');g.addColorStop(.48,color+'2a');g.addColorStop(1,color+'00')
  c.fillStyle=g;c.fillRect(0,0,36,36)
 }))
 let frame=0,last=0,rate=0,amount=0,dir=1,center=0,remote=false,cursor=0
 function spawn(burst){
  const p=particles[cursor];cursor=(cursor+1)%count
  const spread=(Math.random()-.5)*2
  p.start=performance.now();p.life=330+Math.random()*490
  p.Y=center+spread*height*(burst?.24:.31)
  p.reach=(burst?.98:.31+.63*amount)*width*(.19+.78*Math.random()**1.55)
  p.dy=spread*32-22-Math.random()*66
  p.size=1.65+Math.random()**2*1.68;p.curl=(Math.random()-.5)*24
  p.ink=Math.random()<.19?3:spread<0?(Math.random()<.5?0:1):remote?(Math.random()<.5?4:5):(Math.random()<.5?2:3)
 }
 function run(t){
  frame=0
  if(document.hidden){stop();return}
  if(fps&&last&&t-last<1000/fps-1.5){frame=requestAnimationFrame(run);return}
  const dt=Math.max(0,Math.min(50,t-last));last=t
  rate+=dt*.001*(mobile?68:105)*amount**1.45
  while(rate>=1){rate--;spawn(false)}
  ctx.clearRect(0,0,width,height)
  const bright=document.documentElement.dataset.skin==='light'
  let active=0
  for(const p of particles){
   if(!p.life)continue
   const age=Math.max(0,(t-p.start)/p.life)
   if(age>=1){p.life=0;continue}
   active++
   const x=1+p.reach*(1-(1-age)**2.1),y=height/2+(p.Y-center)+p.dy*age*age+p.curl*Math.sin(age*5)
   const lum=Math.min(1,.32+age*7)*(1-age*age)
   const radius=p.size
   ctx.globalAlpha=lum*(bright?.96:.87)
   ctx.drawImage(haze[p.ink+(bright?6:0)],x-radius,y-radius,radius*2,radius*2)
  }
  ctx.globalAlpha=1
  if(active||amount)frame=requestAnimationFrame(run)
  else stop()
 }
 function stop(){
  cancelAnimationFrame(frame);frame=0;last=0;amount=rate=0;canvas.style.display='none'
  for(const p of particles)p.life=0
 }
 document.addEventListener('visibilitychange',()=>{if(document.hidden)stop()})
 return (s,y,a,receive,burst=false)=>{
  if(limitMotion||document.hidden)return
  if(!a&&!burst){amount=0;return}
  if(dir!==s){for(const p of particles)p.life=0;dir=s}
  const ignite=amount<.2&&a>=.2
  amount=burst?0:a;remote=receive;center=innerHeight*y
  canvas.style.display='block';canvas.style.transform='translate3d('+(s===1?0:innerWidth)+'px,'+(center-height/2)+'px,0) scaleX('+s+')'
  if(burst||ignite)for(let i=0;i<(burst?count*.68:count*.24);i++)spawn(burst)
  if(!frame){last=performance.now();frame=requestAnimationFrame(run)}
 }
}
