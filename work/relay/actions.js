// File actions. No automatic clipboard access, and no discovery of installed apps on startup.
let activeChoice=null,removingReceipt=false,receiptRevision=0,draft='',writingText=false
Object.assign(paths,{
 photo:'M5 3h14q2 0 2 2v14q0 2-2 2H5q-2 0-2-2V5q0-2 2-2ZM3 16l5-5 5 5 3-3 5 5M16 7a1.3 1.3 0 1 1-.1 0',
 movie:'M5 4h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2V6q0-2 2-2ZM10 9l5 3-5 3Z',
 music:'M9 17V6l11-2v11M9 10l11-2M9 17a3 2.5 0 1 1-6 0 3 2.5 0 1 1 6 0M20 15a3 2.5 0 1 1-6 0 3 2.5 0 1 1 6 0',
 apps:'M3 4h7v7H3zM14 4h7v7h-7zM3 15h7v6H3zM17.5 15v6m-3-3h6',
 copy:'M9 8h11v13H9zM5 16H4V3h11v1',
 trash:'M3 6h18m-15 1 1 14h10l1-14M9 6V3h6v3m-5 4v7m4-7v7',
 clip:'M9 5H5v16h14V5h-4M9 3h6v4H9zM9 11h6m-6 4h4'
})
function closeChoice(){
 if(!activeChoice)return false
 const {layer,anchor}=activeChoice
 activeChoice=null;anchor.setAttribute('aria-expanded','false');layer.remove()
 return true
}
function chooseMenu(anchor){
 if(busy||drag)return
 if(activeChoice){closeChoice();return}
 const pos=anchor.getBoundingClientRect(),layer=node('div','',document.body)
 layer.id='choiceLayer'
 activeChoice={anchor,layer}
 anchor.setAttribute('aria-expanded','true')
 const pop=node('div','',layer);pop.className='choiceCard';pop.setAttribute('role','menu');pop.setAttribute('aria-label','添加文件')
 const choices=[['photo','图片','image'],['movie','视频','video'],['music','音频','audio'],['folder','其他文件','any']]
 if(native||mobile&&demo)choices.push(['apps','提取 APK','apps'])
 for(const [path,label,kind] of choices){
  const b=node('button','',pop);b.dataset.pick=kind;b.setAttribute('role','menuitem');b.innerHTML=icon(path)
  node('span',label,b)
  b.onclick=()=>{
   closeChoice()
   if(kind==='apps'){if(native)RelayNative.pickCategory('apps');else notify('请在安卓手机上提取应用');return}
   if(native){RelayNative.pickCategory(kind);return}
   const picker=$('input');picker.accept=kind==='any'?'':kind+'/*';picker.click()
  }
 }
 const left=Math.max(10,Math.min(innerWidth-pop.offsetWidth-10,pos.left)),down=innerHeight-pos.bottom>pop.offsetHeight+14||pos.top<pop.offsetHeight
 const y=down?Math.min(innerHeight-pop.offsetHeight-8,pos.bottom+8):pos.top-pop.offsetHeight-8
 Object.assign(pop.style,{left:left+'px',top:Math.max(8,y)+'px',transformOrigin:(pos.x+pos.width/2-left)+'px '+(down?'0':'100%')})
 if(!limitMotion)pop.animate([{opacity:0,transform:'scale(.8) translateY('+(down?-10:10)+'px)'},{opacity:1,transform:'scale(1.016)',offset:.72},{opacity:1,transform:'scale(1)'}],{duration:206,easing:'ease-out'})
 layer.onclick=e=>{if(e.target===layer)closeChoice()}
 layer.onkeydown=e=>{
  if(e.key==='Escape'){e.preventDefault();closeChoice();anchor.focus({preventScroll:true})}
  if(e.key==='ArrowDown'||e.key==='ArrowUp'||e.key==='Tab'){
   e.preventDefault()
   const all=[...pop.children],i=all.indexOf(document.activeElement),next=i+(e.key==='ArrowUp'||e.shiftKey?-1:1)
   all[(next+all.length)%all.length].focus()
  }
 }
 pop.firstChild.focus({preventScroll:true})
}
addEventListener('resize',closeChoice)
function canManageInbox(){return true}
let receiptSet=new Set(),selectingInbox=false
function paintInbox(){
 if(mode===1&&typeof refreshGlass==='function')refreshGlass()
 const list=$('inList')
 list.classList.toggle('selecting',selectingInbox)
 $('inMore').disabled=!inbox.length
 $('inDone').hidden=!selectingInbox
 $('inCount').textContent=selectingInbox?'已选 '+receiptSet.size+' / '+inbox.length:inbox.length
 for(const o of inbox){
  const el=o.el
  if(!el)continue
  const marked=receiptSet.has(o.id)
  if(el.classList.contains('on')!==marked)el.classList.toggle('on',marked)
  if(el.picking!==selectingInbox||el.picked!==marked){
   el.picking=selectingInbox;el.picked=marked
   el.firstChild.setAttribute('aria-label',(selectingInbox?'选择 ':'定位 ')+o.name)
   el.firstChild.nextElementSibling.setAttribute('aria-label',(selectingInbox?'选择 ':'打开所在目录 ')+o.name)
   if(selectingInbox)el.firstChild.setAttribute('aria-pressed',String(marked))
   else el.firstChild.removeAttribute('aria-pressed')
  }
 }
}
function leaveInbox(){receiptSet.clear();selectingInbox=false;paintInbox()}
function activateReceipt(o){
 if(!selectingInbox)return save(o)
 if(receiptSet.has(o.id))receiptSet.delete(o.id);else receiptSet.add(o.id)
 paintInbox()
}
function batchMenu(){
 if(removingReceipt||!inbox.length)return
 const selected=inbox.filter(o=>receiptSet.has(o.id))
 const box=dialog(selected.length?'已选 '+selected.length+' 项':'收件箱选项','bulk')
 if(!selectingInbox)sheetAction(box,'ok','选择记录',()=>{selectingInbox=true;closePanel();paintInbox()})
 if(selected.length!==inbox.length)sheetAction(box,'ok','全选',()=>{selectingInbox=true;receiptSet=new Set(inbox.map(o=>o.id));closePanel();paintInbox()})
 if(selectingInbox){
  sheetAction(box,'sync','反选',()=>{receiptSet=new Set(inbox.filter(o=>!receiptSet.has(o.id)).map(o=>o.id));closePanel();paintInbox()})
  if(selected.length){
   const del=sheetAction(box,'trash','删除所选记录',()=>confirmRemoval(selected))
   del.id='removeSelected';del.classList.add('danger')
  }
  option(box,'取消选择',()=>{closePanel();leaveInbox()})
 }
}
$('inMore').onclick=batchMenu
$('inDone').onclick=leaveInbox
function startSweep(d){
 if(drag!==d||d.scrollOnly||d.sweep)return
 clearTimeout(d.delay)
 const i=inbox.indexOf(d.el.entry)
 if(i<0)return
 stopCoast()
 d.el.skip=selectingInbox=true
 if(d.touch)touchCue('lift')
 d.sweep={base:new Set(receiptSet),from:i,on:!receiptSet.has(d.el.entry.id),end:-1,raf:0,last:performance.now()}
 rangeTo(d,i)
}
function rangeTo(d,i){
 const q=d.sweep
 if(i<0||i===q.end)return
 q.end=i;receiptSet=new Set(q.base)
 for(let j=Math.min(i,q.from);j<=Math.max(i,q.from);j++){
  const id=inbox[j].id
  if(q.on)receiptSet.add(id);else receiptSet.delete(id)
 }
 paintInbox()
}
function sweepFrame(d,now){
 if(drag!==d||!d.sweep)return
 const q=d.sweep,list=$('inList'),r=list.getBoundingClientRect()
 const bottom=Math.min(r.bottom,innerHeight-(mobile?82:0))
 const dt=Math.min(32,Math.max(1,now-q.last))
 q.last=now;q.raf=0
 const zone=Math.min(56,(bottom-r.top)/4)
 const v=d.y>bottom-zone?Math.min(1,(d.y-bottom+zone)/zone):d.y<r.top+zone?Math.max(-1,(d.y-r.top-zone)/zone):0
 const prev=list.scrollTop
 if(v)list.scrollTop+=v*dt*.81
 const x=Math.min(r.right-10,Math.max(r.left+10,d.x))
 const y=Math.min(bottom-6,Math.max(r.top+6,d.y))
 let hit=document.elementFromPoint(x,y)?.closest('#inList .file')
 if(!hit){
  // Cross a gutter or the space below a short final row using the nearest visible tile.
  let best=Infinity
  for(const o of inbox){
   const b=o.el?.getBoundingClientRect()
   if(!b||b.bottom<r.top||b.top>bottom)continue
   const dx=Math.max(0,b.left-x,x-b.right),dy=Math.max(0,b.top-y,y-b.bottom)
   const dist=dx*dx+dy*dy
   if(dist<best){hit=o.el;best=dist}
  }
 }
 if(hit)rangeTo(d,inbox.indexOf(hit.entry))
 if(v&&list.scrollTop!==prev)q.raf=requestAnimationFrame(t=>sweepFrame(d,t))
}
function sheetAction(box,k,label,on){
 const b=option(box,label,on);b.insertAdjacentHTML('afterbegin',icon(k));b.classList.add('sheetAction');return b
}
function receiptMenu(o){
 if(removingReceipt||!inbox.includes(o))return
 const box=dialog('文件操作','receipt')
 const head=node('div','',box);head.className='receiptHead'
 const thumb=new Image();thumb.alt='';thumb.src=o.url||iconTile(extOf(o));head.append(thumb)
 const desc=node('div','',head);node('strong',o.name,desc);node('small',fmt(o.size),desc)
 if(o.external)sheetAction(box,'file','打开文件',()=>{closePanel();if(native)RelayNative.openReceipt(o.id);else save(o)})
 sheetAction(box,!native||o.external?'folder':'down',!native||o.external?'打开所在文件夹':'导出到文件夹',()=>{closePanel();save(o)})
 if(/\.txt$/i.test(o.name)&&native)sheetAction(box,'clip','查看和复制文字',()=>receiptText(o))
 sheetAction(box,'copy','复制文件名',async()=>{
  try{if(native)RelayNative.copyName(o.id);else await navigator.clipboard.writeText(o.name);closePanel();if(!native)notify('已复制文件名')}
  catch{$('message').textContent='当前无法复制文件名'}
 })
 const del=sheetAction(box,'trash','删除记录',()=>confirmRemoval(o));del.classList.add('danger');del.id='removeReceipt'
}
async function receiptText(o){
 const box=dialog('接收的文字','textView')
 const pre=node('pre','正在读取…',box);pre.className='textPreview'
 try{
  const {text,more}=await api('receiptText',{id:o.id})
  if(!pre.isConnected)return
  pre.textContent=text
  if(more){node('p','这里只预览开头部分，完整文字保存在原文件中。',box);sheetAction(box,'file','打开完整文件',()=>{closePanel();if(o.external)RelayNative.openReceipt(o.id);else save(o)})}
  else{const b=node('button','复制文字',box);b.className='primary';b.onclick=()=>{RelayNative.copyText(o.id);closePanel()}}
 }catch{pre.textContent='文件已移动或无法读取。'}
}
function confirmRemoval(item){
 const chosenRows=Array.isArray(item)?item:[item]
 const ids=chosenRows.map(o=>o.id)
 const box=dialog(ids.length===1?'删除这条记录？':'删除 '+ids.length+' 条记录？','erase')
 const name=node('strong',chosenRows.slice(0,2).map(o=>o.name).join('、')+(ids.length>2?' 等':''),box);name.className='receiptName'
 const check=node('label','',box);check.className='dropFile'
 const cb=node('input','',check);cb.type='checkbox';cb.checked=false;cb.id='eraseLocal'
 node('span','同时删除本机文件',check)
 const hint=node('p','',box);hint.className='deletionHint'
 const row=node('div','',box);row.className='actionPair'
 const cancel=node('button','取消',row);cancel.onclick=()=>closePanel()
 const confirm=node('button','',row);confirm.id='confirmRemoval'
 cb.onchange=()=>{
  hint.textContent=cb.checked?'所选文件将从本机删除，操作无法撤销。':(native&&chosenRows.some(o=>!o.external)?'本机文件会保留。若还需要使用，请先导出。':'本机已下载的文件会保留。')
  confirm.textContent=cb.checked?'删除记录和文件':'仅删除记录'
 }
 cb.onchange()
 confirm.onclick=async()=>{
  if(removingReceipt||!ids.length)return
  const file=cb.checked
  removingReceipt=confirm.disabled=cancel.disabled=cb.disabled=true
  try{
   const status=demo?{removed:ids,failed:[]}:await api('eraseReceipt',{ids,file})
   const gone=new Set(status.removed)
   receiptRevision++
   inbox=inbox.filter(x=>!gone.has(x.id))
   receiptSet=new Set(status.failed||[]);selectingInbox=!!receiptSet.size
   syncRows(true);update();paintInbox();refreshGlass()
   if(confirm.isConnected)closePanel()
   notify(receiptSet.size?'已删除 '+gone.size+' 条，另有 '+receiptSet.size+' 条未删除':status.missing?'文件已不在原位置，记录已删除':file?'记录和本机文件已删除':'已删除记录，本机文件已保留')
   wakeRelay()
  }catch(e){if(confirm.isConnected)$('message').textContent=e.message||'无法删除，请重试'}
  finally{removingReceipt=confirm.disabled=cancel.disabled=cb.disabled=false}
 }
}
function composeText(anchor){
 const to=recipient()
 if(!to||busy||writingText){
  if(!limitMotion)anchor.animate([{boxShadow:'0 0 0 0 #409cff00'},{boxShadow:'0 0 17px 4px #459bff55',offset:.4},{boxShadow:'0 0 0 0 #409cff00'}],{duration:495,easing:'ease-out'})
  return
 }
 clearTimeout(draftExpiry)
 const box=dialog('发送文字','compose')
 const tag=node('div','',box);tag.className='textTarget';tag.innerHTML=icon(to.type==='pc'?'pc':'phone');node('span',to.name,tag)
 const input=node('textarea','',box);input.id='composeBody';input.spellcheck=false;input.setAttribute('autocorrect','off');input.setAttribute('autocapitalize','off');input.placeholder='在这里输入或粘贴文字';input.setAttribute('aria-label','要发送的文字');input.value=draft
 const bottom=node('div','',box);bottom.className='composeActions'
 const counter=node('span','',bottom),go=node('button','发送',bottom)
 go.className='primary';go.id='sendText'
 input.oninput=()=>{draft=input.value;go.disabled=!/\S/.test(draft);counter.textContent=draft.length.toLocaleString()+' 字符'}
 input.oninput()
 input.onkeydown=e=>{if((e.ctrlKey||e.metaKey)&&e.key==='Enter'&&!e.isComposing){e.preventDefault();go.click()}}
 input.focus({preventScroll:true})
 go.onclick=async()=>{
  if(writingText||busy||!input.value.trim())return
  if(recipient()?.id!==to.id){$('message').textContent='接收设备已离线，请重新选择。文字已保留。';return}
  const value=input.value
  writingText=input.readOnly=go.disabled=true
  try{
   if(new Blob([value]).size>8*1024*1024)throw Error('临时文字最多 8 MiB，请分段发送')
   if(!input.isConnected||!$('modal').open||recipient()?.id!==to.id){
    if(input.isConnected)$('message').textContent='请重新选择接收设备，文字已保留。'
    return
   }
   input.blur()
   await new Promise(resolve=>requestAnimationFrame(resolve))
   const r=$('modal').getBoundingClientRect(),cx=r.x+r.width/2,cy=r.y+r.height/2
   const dev=$('devices').querySelector('.current')?.getBoundingClientRect()
   const d=dev&&dev.left+dev.width*.5<innerWidth/2?1:-1
   const y=Math.min(.69,Math.max(.32,cy/innerHeight-.04))
   if(!limitMotion){
    const anim=$('modal').animate([{opacity:1,transform:'scale(1)'},{opacity:.97,transform:'scale(.98)',offset:.23},{opacity:.2,transform:'scale(.13)',borderRadius:'85px'}],{duration:194,easing:'cubic-bezier(.54,.01,.78,.49)',fill:'forwards'})
    await anim.finished.catch(()=>{})
    anim.cancel()
   }
   if(!input.isConnected||!$('modal').open)return
   closePanel()
   const done=await sendNote(value,to.id,cx,cy,d,y)
   if(done)clearDraft()
  }catch(e){
   if(input.isConnected&&$('modal').open)$('message').textContent=e.message||'未能准备文字，请重试'
   else notify(e.message||'未能发送文字，稍后可重试')
  }finally{
   if(draft&&!$('modal').open){clearTimeout(draftExpiry);draftExpiry=setTimeout(clearDraft,300000)}
   input.readOnly=writingText=go.disabled=false
  }
 }
}
// Clipboard messages use their own short-lived offer. They never enter the file pipeline.
async function sendNote(value,to,cx,cy,d,y){
 const body=new Blob([value],{type:'text/plain;charset=utf-8'}),size=body.size
 if(size>8*1024*1024)throw Error('临时文字最多 8 MiB，请分段发送')
 let id,started=false
 try{
  if(!recipient(to)||peer!==to)throw Error('接收设备已离线')
  busy=true;update()
  await launchText(to,cx,cy,d,y)
  if(demo){notify('预览模式未发送文字');return false}
  if(!recipient(to)||peer!==to)throw Error('接收设备已离线')
  flash(y)
  let offer
  try{offer=await api('clipOffer',{server:to,size,side:d,y})}
  catch{throw Error('无法发送临时文字，请检查连接和对方版本')}
  id=offer.id
  if(!id||!/^[a-f0-9-]{36}$/.test(id))throw Error('请将对方的 Relay 更新到 0.18 或更高版本')
  if(offer.state==='pending'){notify('等待对方接收文字…');light(0,y)}
  const until=Date.now()+120000
  while(offer.state==='pending'&&Date.now()<until){await delay(480);offer=await api('wait',{id,server:to})}
  if(offer.state!=='ok')throw Error(offer.state==='no'?'对方已拒绝':'确认已过期')
  if(native){
   started=true
   let offset=0
   for(let i=0;i<value.length;){
    let end=Math.min(i+49152,value.length)
    if(end<value.length&&/[\ud800-\udbff]/.test(value[end-1]))end--
    const part=await api('clipPart',{id,size,offset,text:value.slice(i,end)})
    offset=part.next;i=end
   }
   if(offset!==size)throw Error('文字编码有误，请重试')
  }
  const result=await api('clipPut',{server:to,id,size},native?null:body)
  if(!result.ok)throw Error('未能确认对方收到文字')
  started=false
  notify('文字已送达');return true
 }finally{
  if(started)api('clipAbort',{id}).catch(()=>{})
  busy=false;light(0,y);update()
 }
}
function touchCue(kind){
 if(!native||document.hidden)return
 try{RelayNative.touchCue?.(kind)}catch{}
}
function noteAction(row,title,k,main){
 const b=node('button','',row);b.type='button';b.dataset.lens=k
 const cap=node('span','',b);cap.setAttribute('data-qg-glyph','')
 cap.innerHTML=icon(k);node('span',title,cap)
 if(main)b.id='copyNote'
 return b
}
function mountNoteLenses(qn,buttons){
 if(!window.QyinGlass?.button||limitMotion)return
 qn.lenses=[]
 for(const b of buttons){
  try{qn.lenses.push(window.QyinGlass.button(b,{
   quality:'light',appearance:'interaction',reflection:'crystal',material:glassChoice==='standard'?.63:.23,
   keepHostPaint:true,contentMotion:'subtle',dispersion:0,ambient:false,shine:.84,refraction:0,
   thickness:.83,radius:24,opacity:.22,follow:.75,stretch:.72,release:.84
  }))}catch{}
 }
}
let shownNote=null,lastDropped='',draftExpiry=0
function clearDraft(){
 clearTimeout(draftExpiry);draft=''
 const input=$('composeBody')
 if(input)input.value=''
}
function discardNote(){
 const q=shownNote
 if(!q)return
 shownNote=null;lastDropped=q.id
 clearTimeout(q.timer)
 for(const lens of q.lenses||[])lens?.destroy?.()
 q.text='';q.orb?.remove()
 if(opening==='note')$('dialogBody').replaceChildren()
 api('clipDrop',{id:q.id}).catch(()=>{}).finally(()=>wakeRelay())
}
async function showNote(meta){
 if(shownNote||!meta||meta.id===lastDropped||document.hidden||drag||busy||activeChoice||$('modal').open)return
 const q=shownNote={id:meta.id,text:'',orb:null}
 q.timer=setTimeout(()=>{if(shownNote===q){if(opening==='note')closePanel();discardNote()}},Math.max(1,meta.left||1))
 try{
  const cx=innerWidth*.5,cy=innerHeight*.5
  if(!limitMotion){
   const orb=q.orb=node('div','',document.body);orb.className='messageOrb arrivingOrb'
   const pos=(x,y,k)=>'translate3d('+x+'px,'+y+'px,0) translate(-50%,-50%) scale('+k+')'
   const x=meta.side===1?-24:innerWidth+24,y=innerHeight*meta.y
   showEdge(meta.side,meta.y)
   const move=orb.animate([
    {transform:pos(x,y,.6),opacity:.1},{transform:pos(x+meta.side*52,y-8,.92),opacity:1,offset:.18},
    {transform:pos(x*.48+cx*.52,Math.min(y,cy)-34,1),opacity:1,offset:.49},
    {transform:pos(cx+meta.side*6,cy,1.12),opacity:1,offset:.82},{transform:pos(cx,cy,1),opacity:1}
   ],{duration:475,easing:'linear',fill:'both'})
   await Promise.race([move.finished.catch(()=>{}),delay(650)])
   orb.remove();q.orb=null
  }
  if(shownNote!==q)return
  if(document.hidden||drag||activeChoice||$('modal').open){clearTimeout(q.timer);shownNote=null;return}
  const box=dialog('收到临时文字','note')
  const from=node('p','来自 '+meta.name,box);from.className='noteFrom'
  const pre=node('pre','正在接收…',box);pre.className='textPreview';pre.id='noteBody';pre.tabIndex=0;pre.dir='auto'
  const pager=node('div','',box);pager.className='notePages';pager.hidden=true
  const prev=node('button','上一段',pager),num=node('span','',pager),next=node('button','下一段',pager)
  const row=node('div','',box);row.className='actionPair'
  const dismiss=noteAction(row,'关闭','x',false);dismiss.onclick=closePanel
  const copy=noteAction(row,'复制','copy',true);copy.disabled=true
  mountNoteLenses(q,[dismiss,copy])
  if(!limitMotion)$('modal').animate([{transform:'scale(.12)',opacity:.38,borderRadius:'90px'},{transform:'scale(1.018)',opacity:1,offset:.76},{transform:'scale(1)',opacity:1}],{duration:278,easing:'cubic-bezier(.16,.64,.29,1)'})
  const pages=[];let offset=0,index=0
  do{
   const part=await api('clipRead',{id:q.id,offset})
   if(shownNote!==q||!pre.isConnected)return
   if(typeof part.text!=='string'||!part.text||offset+part.text.length>meta.size)throw Error()
   pages.push(part.text);offset+=part.text.length
   if(pages.length===1)pre.textContent=part.text
   if(!part.more)break
  }while(true)
  if(!native)q.text=pages.join('')
  const page=i=>{index=i;pre.textContent=pages[i];pre.scrollTop=0;num.textContent=(i+1)+' / '+pages.length;prev.disabled=i===0;next.disabled=i+1===pages.length}
  if(pages.length>1){
   pager.hidden=false;page(0);prev.onclick=()=>page(index-1);next.onclick=()=>page(index+1);copy.querySelector('[data-qg-glyph] span').textContent='复制全部'
  }
  copy.disabled=false
  copy.onclick=async()=>{
   if(shownNote!==q)return
   copy.disabled=true
   try{
    if(native){const out=await api('clipCopy',{id:q.id});if(!out.ok)throw Error()}
    else await navigator.clipboard.writeText(q.text)
    if(shownNote===q){touchCue('copy');closePanel();discardNote();notify('已复制到剪贴板')}
   }catch{copy.disabled=false;$('message').textContent='系统无法一次复制这些文字，请选中内容分段复制。'}
  }
 }catch{
  if(shownNote!==q)return
  if(opening==='note')closePanel()
  discardNote();notify('临时文字已过期或无法读取')
 }
}
async function launchText(server,x,y,s,level){
 if(limitMotion)return
 const orb=node('div','',document.body);orb.className='messageOrb'
 const X=s===1?-24:innerWidth+24,Y=innerHeight*level
 const from=(x,y,k)=>'translate3d('+x+'px,'+y+'px,0) translate(-50%,-50%) scale('+k+')'
 const anim=orb.animate([
  {transform:from(x,y,.7),opacity:.6},{transform:from(x+s*10,y-6,1.13),opacity:1,offset:.19},
  {transform:from((2*x+X)/3,Math.min(y,Y)-41,1),opacity:1,offset:.53},
  {transform:from(X+s*40,Y-6,.87),opacity:.97,offset:.86},{transform:from(X,Y,.66),opacity:0}
 ],{duration:545,easing:'linear',fill:'both'})
 orient(s)
 const start=performance.now()
 let request=0
 function frame(t){
  const p=Math.min(1,(t-start)/545)
  if(p>.32&&recipient(server)&&!document.hidden){
   const power=Math.min(1,(p-.32)*1.8)
   light(power,level)
   const m={server,side:s,a:power,y:level,cut:-1,tilt:0}
   motion=m
   if(!demo){queuedMotion=m;flushMotion()}
  }
  if(p<1)request=requestAnimationFrame(frame)
 }
 request=requestAnimationFrame(frame)
 try{await Promise.race([anim.finished.catch(()=>{}),delay(740)])}
 finally{cancelAnimationFrame(request);orb.remove();endMotion();light(0,level)}
}
