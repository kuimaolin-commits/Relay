require('./contact.cjs')
const fs=require('fs'),get=f=>fs.existsSync('work/relay/'+f)?fs.readFileSync('work/relay/'+f,'utf8'):''
// All UI labels use the release version. Stop before packaging mismatched native builds.
const version=get('AndroidManifest.xml').match(/android:versionName="(\d+\.\d+)"/)?.[1]
const repo=get('src/Tray.cs').match(/const string Repository="(https:\/\/github\.com\/[\w.-]+\/[\w.-]+)"/)?.[1]
if(!version||!['AssemblyFileVersion','AssemblyVersion'].every(name=>get('src/Tray.cs').includes(name+'("'+version+'.0.0")'))||
 !get('installer/Relay.iss').includes('#define Release "'+version+'"')||!get('installer/使用说明.txt').includes('Relay '+version+' ·'))throw Error('Check Android and Windows versions')
if(!repo||!get('src/SettingsSheet.java').includes('REPOSITORY="'+repo+'"')||!get('installer/Relay.iss').includes('AppPublisherURL='+repo))throw Error('Check Relay project links')
const mark=fs.readFileSync('outputs/Relay/RelayMark.png').toString('base64')
fs.writeFileSync('work/relay/ui.html',get('base.html').replace('/*actions17*/',()=>get('actions.css')).replace('<script>',()=>'<script>\\n'.replace('\\n','\n')+get('v3ui.js')+'\n').replace('/*boot*/',()=>get('embers.js')+'\n'+get('aurora.js').replace(/(BLOOM|LENS)_MAP/g,(_,key)=>fs.readFileSync(__dirname+'/'+key.toLowerCase()+'.png').toString('base64')).replace(/CONTACT([01])/g,(_,i)=>fs.readFileSync(__dirname+'/contact'+i+'.png').toString('base64'))+'\n'+get('light.js')+'\n'+get('gestures.js')+'\n'+get('card.js')+'\n'+get('actions.js')+'\n'+get('pcflash.js')+'\n'+get('flash.js')+'\n'+get('client.js')).replaceAll('{{RELAY_VERSION}}',version).replaceAll('{{RELAY_REPOSITORY}}',repo).replaceAll('{{RELAY_MARK}}',mark))
fs.copyFileSync('work/relay/board.html','outputs/Relay/Preview.html')

