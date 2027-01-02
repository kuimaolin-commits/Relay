// Keeping the mounted list lets a transfer-mode change preserve every selected file.
var flashMode=false
let flashInfo={},flashSeen='',autoTarget='',flashChanging=false
const flashNative=!!(window.RelayNative?.flash&&window.RelayNative?.flashState)
const canFlash=flashNative||!!window.__relayFlash?.state
const flashBolt='<svg viewBox="0 0 24 24" fill="none" aria-hidden="true"><path d="M14 2 4 14h7l-1 8 10-12h-7l1-8Z" stroke="currentColor" stroke-width="1.9" stroke-linejoin="round"/></svg>'
function visibleRelayPeers(){return peers.filter(p=>p.online&&(flashMode?p.flash:!canFlash||!p.flash))}
function closeFlashConnection(){
 if(drag)return
 flashCommand('disconnect')
 if(flashMode)chooseTransport(false,true)
 $('resumeFlash').hidden=true
}
function flashCommand(action,key=''){
 if(!canFlash)return
 if(drag&&['join','retry','leave'].includes(action))return
 if(flashNative)RelayNative.flash(action,key)
 else window.__relayFlash.action(action,key)
}
function readFlash(force=false){
 if(!canFlash)return
 const encoded=(flashNative?RelayNative.flashState():window.__relayFlash.state())||'{}'
 if(!flashMode){
  const state=JSON.parse(encoded)
  $('resumeFlash').hidden=!(state.active&&state.connected)
  if(!flashChanging&&state.active&&force==='restore')chooseTransport(true)
  return
 }
 if(!force&&encoded===flashSeen)return
 flashSeen=encoded
 try{flashInfo=JSON.parse(encoded)}catch{flashInfo={}}
 const online=visibleRelayPeers(),d=flashInfo,ready=online.length>0&&d.connected
 const band=d.frequency>=5925?'6 GHz':d.frequency>=4900?'5 GHz':d.frequency>=2400?'2.4 GHz':''
 if(!ready&&autoTarget){autoTarget='';peer=pickedTarget=''}
 if(ready&&!autoTarget&&online.length===1){
  autoTarget=online[0].id;peer=pickedTarget=autoTarget
  if(!document.hidden&&!mode&&!busy)signalPick(peer)
 }
 const waiting=!d.active&&!d.busy,openSettings=flashNative&&!!d.help,failed=waiting&&!!(d.help||d.status)
 let phase='scan',heading=d.ap?'等待设备加入':'正在查找附近设备',detail=d.status||'请在另一台设备上打开「闪连互传」'
 if(ready){
  phase='ready';heading='闪连已就绪'
  detail=band?band+' · Wi-Fi 直连':d.ap?'已加入闪连网络':'已通过 Wi-Fi 直连'
 }else if(d.busy){
  phase='idle';heading='其他直连正在使用';detail='请先在设置里断开其他直连或热点'
 }else if(d.connected){
  phase='joining';heading='正在确认设备';detail='直连已建立，正在等待对方的 Relay 响应'
 }else if(d.joining){
  phase='joining';heading='正在建立直连'
 }else if(waiting){
  phase=failed?'error':'idle';heading=openSettings?'需要系统授权':failed?'闪连暂不可用':'闪连待启动'
  detail=d.status||'请在两台设备上打开「闪连互传」'
 }
 $('flashDiscovery').dataset.phase=phase
 $('flashHeading').textContent=heading;$('flashDetail').textContent=detail
 const b=$('flashAction')
 b.hidden=!waiting&&!ready&&!d.joining&&!d.connected
 b.textContent=ready||d.connected?'断开':d.joining?'取消':openSettings?'去设置':'重试'
 b.onclick=()=>{if(d.connected||d.joining)closeFlashConnection();else flashCommand(openSettings?'help':'retry')}
 $('deviceTitle').textContent=ready?'已连接设备':online.length?'附近设备':'可闪连的设备'
 $('deviceTitle').hidden=!ready&&!d.devices?.length
 $('devices').hidden=$('deviceTitle').hidden
 deviceUI()
}
function renderFlashCandidates(container){
 for(const d of flashInfo.devices||[]){
  const el=node('button','',container);el.className='machine flashPeer'
  el.innerHTML=icon('phone')+'<div><strong></strong><small>轻点连接</small></div>'+flashBolt
  el.querySelector('strong').textContent=d.name
  el.setAttribute('aria-label','闪连 '+d.name)
  el.onclick=()=>{touchCue('select');flashCommand('join',d.key)}
 }
}
function chooseTransport(direct,disconnected=false){
 if(!canFlash||direct===flashMode)return
 if(drag)return
 const keepConnection=!direct&&!disconnected&&flashInfo.connected&&(isFlashTransfer()||busy)
 $('resumeFlash').hidden=!keepConnection
 flashChanging=true
 flashMode=direct;peer=pickedTarget=autoTarget=flashSeen=''
 $('titleLabel').textContent=direct?'闪连互传':'互传'
 $('flashDiscovery').hidden=!direct;$('deviceTitle').hidden=false;$('devices').hidden=false
 $('deviceTitle').textContent='附近设备'
 $('feed').scrollTop=0
 if(direct){readFlash(true);flashCommand('open')}
 else{if(!keepConnection&&!disconnected)flashCommand('leave');deviceUI();wakeRelay()}
 if(!limitMotion){
  const target=direct?$('flashDiscovery'):$('devices')
  target.animate([{opacity:.1,transform:'translateY(-9px) scale(.985)'},{opacity:1,transform:'none'}],{duration:245,easing:'cubic-bezier(.2,.85,.22,1)'})
 }
 flashChanging=false
}
function transportMenu(anchor){
 if(drag||activeChoice)return
 const pos=anchor.getBoundingClientRect(),layer=node('div','',document.body)
 layer.id='choiceLayer';activeChoice={anchor,layer};anchor.setAttribute('aria-expanded','true')
 const menu=node('div','',layer);menu.className='choiceCard transportMenu'
 menu.setAttribute('role','menu');menu.setAttribute('aria-label','互传方式')
 for(const [direct,name,hint] of [[false,'互传','同一局域网'],[true,'闪连互传','Wi-Fi 直连，无需路由器']]){
  const b=node('button','',menu)
  b.setAttribute('role','menuitemradio');b.setAttribute('aria-checked',String(flashMode===direct))
  b.innerHTML=direct?flashBolt:icon('sync')
  const info=node('span','',b)
  node('strong',name,info);node('small',hint,info)
  if(flashMode===direct)b.insertAdjacentHTML('beforeend',icon('ok'))
  b.onclick=()=>{closeChoice();chooseTransport(direct)}
 }
 Object.assign(menu.style,{left:Math.max(10,Math.min(innerWidth-menu.offsetWidth-10,pos.left-3))+'px',top:Math.max(8,Math.min(innerHeight-menu.offsetHeight-10,pos.bottom+7))+'px',transformOrigin:'26px 0'})
 if(!limitMotion)menu.animate([{opacity:0,transform:'scale(.85) translateY(-5px)'},{opacity:1,transform:'scale(1.015)',offset:.75},{transform:'scale(1)'}],{duration:218,easing:'ease-out'})
 layer.onclick=e=>{if(e.target===layer)closeChoice()}
 layer.onkeydown=e=>{if(e.key==='Escape'){closeChoice();anchor.focus({preventScroll:true})}}
}
if(canFlash){
 $('resumeFlash').onclick=()=>chooseTransport(true)
 const title=$('title')
 title.innerHTML='<button id="transport" aria-haspopup="menu" aria-expanded="false"><span id="titleLabel">互传</span><svg width="20" height="20" viewBox="0 0 20 20" fill="none"><path d="m5 8 5 5 5-5" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/></svg></button>'
 $('transport').onclick=e=>transportMenu(e.currentTarget)
 setTimeout(()=>readFlash('restore'),130)
}
