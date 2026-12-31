const cardWidth=()=>innerWidth<=680?Math.max(128,Math.min(158,innerWidth*16/45)):128
function cardShape(cut,tilt){
 const t=Math.sin(Math.PI*Math.max(0,Math.min(1,cut||0)))
 return 'rotate('+(tilt||0)+'deg) scale('+(1+.116*t)+','+(1-.036*t)+')'
}
// The wire preview is an 80 x 60 RGB565 tile plus up to two 32 x 24 layers. No original bytes, metadata or filename.
function tile(img,W=80,H=60){
 if(!img?.naturalWidth)return ''
 const el=document.createElement('canvas');el.width=W;el.height=H
 const c=el.getContext('2d'),r=Math.max(W/img.naturalWidth,H/img.naturalHeight)
 const w=r*img.naturalWidth,h=r*img.naturalHeight
 c.fillStyle='#323745';c.fillRect(0,0,W,H);c.imageSmoothingQuality='high'
 try{
 c.drawImage(img,(W-w)/2,(H-h)/2,w,h)
 const b=c.getImageData(0,0,W,H).data
 let raw=''
 for(let i=0;i<b.length;i+=4){
 const v=((b[i]&248)<<8)|((b[i+1]&252)<<3)|(b[i+2]>>3)
 raw+=String.fromCharCode(v&255,v>>8)}
 return btoa(raw)
 }catch{return ''}
}
function cardFor(d){
 if(!d?.o||!d.el||!canPreview()||peer!==d.dest)return
 if(!d.card){
 const file=d.o.file
 const ext=(file.name.match(/\.([a-z0-9]{1,5})$/i)?.[1]||'FILE').toUpperCase()
 d.card={count:Math.min(256,d.batch.length),ext,pixels:tile(d.el.querySelector('img')),layers:d.batch.slice(1,3).map(o=>tile(o.el?.querySelector('img'),32,24))}
 }
 return d.card
}
let remoteCard=null,remoteSide,cardTimer
function retireCard(){
 const n=remoteCard;if(!n)return
 remoteCard=null
 n.style.opacity=0
 n.style.transform='translate3d('+(-remoteSide*145)+'px,-50%,0) scale(.68)'
 setTimeout(()=>n.remove(),180)
}
function renderEdgeCard(m){
 if(!m.a){retireCard();return}
 if(m.card){
 const q=m.card
 if(remoteCard)remoteCard.remove()
 const root=remoteCard=document.createElement('div')
 root.style.cssText='position:fixed;pointer-events:none;z-index:15;width:var(--tile-width);height:calc(var(--tile-width)*.75);opacity:0;transform:scale(.68);will-change:transform,opacity'
 const count=Math.min(32,Math.max(1,q.count|0))
 for(let i=Math.min(2,count-1);i>=0;i--){
 const b=document.createElement('div')
 b.style.cssText='position:absolute;inset:0;border-radius:12.5% / 16.667%;overflow:hidden;display:grid;place-items:center;font:600 14px system-ui;color:white;background:linear-gradient(150deg,#abd5ff,#416dd6);box-shadow:0 6px 16px #0004,0 0 0 .75px #ffffffa8;transform:translate('+(-i*4)+'px,'+(i*4)+'px) rotate('+(-i*7)+'deg)'
 root.append(b)
 const pixels=i?q.layers?.[i-1]:q.pixels,W=i?32:80,H=i?24:60
 if(i)b.style.background='linear-gradient(130deg,#abbff7d9,#c4d5ef75)'
 if(pixels?.length===W*H*8/3&&/^[A-Za-z0-9+/]+$/.test(pixels)){
 const raw=atob(pixels),img=document.createElement('canvas')
 img.style.cssText="width:100%;height:100%";img.width=W;img.height=H
 const c=img.getContext('2d'),buf=c.createImageData(W,H)
 for(let j=0;j<W*H;j++){
 const p=raw.charCodeAt(j*2)|(raw.charCodeAt(j*2+1)<<8)
 buf.data[4*j]=(p>>11)*255/31;buf.data[4*j+1]=((p>>5)&63)*255/63
 buf.data[4*j+2]=(p&31)*255/31;buf.data[4*j+3]=255}
 c.putImageData(buf,0,0)
 putGlass(b,refract(img,!!i));if(!i)root.main=b;distortion(b,m.a,m.cut)
 }else if(!i)b.textContent=(q.ext||'FILE').slice(0,5)
 const rim=document.createElement('div')
 rim.style.cssText='position:absolute;inset:0;border-radius:inherit;box-shadow:inset 0 1px 1px #fff9,inset 0 -1px 2px #fff6,inset 0 0 6px #769cff70'
 b.append(rim)
 }
 if(count>1){const badge=document.createElement('b');badge.textContent=count
 badge.style.cssText='position:absolute;right:-6px;top:-6px;background:#197af7;border:1px solid #fffd;border-radius:16px;padding:3px 7px;color:white;font:bold 12px system-ui';root.append(badge);root.badge=badge}
 document.body.append(root)
 }
 if(!remoteCard)return
 const s=remoteSide=m.side,el=remoteCard,cut=m.cut??m.a
 el.style.left=s===1?'0':'auto';el.style.right=s===1?'auto':'0'
 if(el.badge)el.badge.hidden=cut<(s===1?.105:.895)
 if(el.main)distortion(el.main,m.a,cut)
 el.style.top=m.y*100+'%'
 el.style.opacity=cut<-.07?0:1
 el.style.transform='translate3d('+(s*cardWidth()*(cut-1))+'px,-50%,0) '+cardShape(cut,m.tilt)
}
