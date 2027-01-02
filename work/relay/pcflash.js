// Windows bridge: host.cjs exposes /flash and /state.flash, there is no RelayNative on PC.
let pcFlash={active:false,connected:false,frequency:0,busy:false,joining:false,help:'',status:'',devices:[],ap:true}
let pcFlashSequence=0,pcFlashPending=false,pcFlashFirst=true
async function pcFlashRequest(action){
 const sequence=++pcFlashSequence
 pcFlashPending=true;pcFlashFirst=false
 try{
  const r=await fetch('/flash',{method:'POST',headers:{Authorization:'Bearer '+location.hash.slice(1),'Content-Type':'application/json'},body:JSON.stringify({action}),signal:AbortSignal.timeout?.(12000)})
  if(!r.ok)throw Error('flash')
  const state=await r.json()
  if(sequence!==pcFlashSequence)return
  pcFlash=state
 }catch{
  if(sequence!==pcFlashSequence)return
  pcFlash={...pcFlash,active:false,connected:false,status:'电脑闪连未响应，请检查无线网卡后重试。',help:'flash'}
 }finally{
  if(sequence===pcFlashSequence){
   pcFlashPending=false
   readFlash(true)
  }
 }
}
window.__relayFlash={
 state(){return JSON.stringify(pcFlash)},
 action(action){
  if(action==='help'||action==='join'||action==='pause')return
  if(action==='open'||action==='retry'){
   if(pcFlashPending&&pcFlash.active)return
   // Returning during a transfer must not tear down a confirmed connection.
   if(pcFlash.active&&pcFlash.connected){readFlash(true);return}
   pcFlash={...pcFlash,active:true,connected:false,help:'',status:'正在启动电脑闪连…'}
   if(flashMode)readFlash(true)
   pcFlashRequest('open');return
  }
  pcFlash={...pcFlash,active:false,connected:false,devices:[],status:'',help:''}
  if(flashMode)readFlash(true)
  pcFlashRequest(action)
 }
}
window.__relayFlashSync=function(data,atSequence){
 if(!data?.flash||pcFlashPending||atSequence!==undefined&&atSequence!==pcFlashSequence)return
 const first=pcFlashFirst;pcFlashFirst=false
 const next=data.flash
 if(JSON.stringify(next)===JSON.stringify(pcFlash))return
 pcFlash=next
 readFlash(first&&!flashMode?'restore':true)
}
