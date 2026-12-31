require('./contact.cjs')
const fs=require('fs'),get=f=>fs.existsSync('work/relay/'+f)?fs.readFileSync('work/relay/'+f,'utf8'):''
fs.writeFileSync('work/relay/ui.html',get('base.html').replace('/*actions17*/',()=>get('actions.css')).replace('<script>',()=>'<script>\\n'.replace('\\n','\n')+get('v3ui.js')+'\n').replace('/*boot*/',()=>get('embers.js')+'\n'+get('aurora.js').replace(/(BLOOM|LENS)_MAP/g,(_,key)=>fs.readFileSync(__dirname+'/'+key.toLowerCase()+'.png').toString('base64')).replace(/CONTACT([01])/g,(_,i)=>fs.readFileSync(__dirname+'/contact'+i+'.png').toString('base64'))+'\n'+get('light.js')+'\n'+get('gestures.js')+'\n'+get('card.js')+'\n'+get('actions.js')+'\n'+get('pcflash.js')+'\n'+get('flash.js')+'\n'+get('client.js')))
fs.copyFileSync('work/relay/board.html','outputs/Relay/Preview.html')

