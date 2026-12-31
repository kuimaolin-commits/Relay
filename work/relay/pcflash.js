// Windows bridge: host.cjs exposes /flash and /state.flash, there is no RelayNative on PC.
let pcFlash={active:false,connected:false,frequency:0,busy:false,joining:false,help:'',status:'',devices:[],ap:true}
function pcFlashRequest(action){
 fetch('/flash',{method:'POST',headers:{Authorization:'Bearer '+location.hash.slice(1),'Content-Type':'application/json'},body:JSON.stringify({action})})
 .then(r=>r.ok?r.json():null).then(s=>{if(s){pcFlash=s;if(flashMode)readFlash(true);else readFlash('restore')}})
 .catch(()=>{pcFlash.status='电脑闪连不可用';if(flashMode)readFlash(true)})
}
window.__relayFlash={
 state(){return JSON.stringify(pcFlash)},
 action(action){
  if(action==='help'||action==='join'||action==='pause')return
  if(action==='open'||action==='retry'){
   pcFlash.active=true;pcFlash.connected=false;pcFlash.help='';pcFlash.status='正在启动电脑闪连…'
   if(flashMode)readFlash(true)
   pcFlashRequest('open');return
  }
  pcFlash.active=false;pcFlash.connected=false;pcFlash.devices=[];pcFlash.status='';pcFlash.help=''
  if(flashMode)readFlash(true)
  pcFlashRequest(action)
 }
}
window.__relayFlashSync=function(data){
 if(!data||!data.flash)return
 const next=data.flash
 if(JSON.stringify(next)===JSON.stringify(pcFlash))return
 pcFlash=next
 if(flashMode)readFlash(true);else readFlash('restore')
}
