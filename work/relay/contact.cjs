// Precompute the light field once per build for WebView and WPF.
const fs=require('fs'),z=require('zlib'),path=require('path')
function int(n){let b=Buffer.alloc(4);b.writeUInt32BE(n>>>0);return b}
function chunk(type,b){let d=Buffer.concat([Buffer.from(type),b]);return Buffer.concat([int(b.length),d,int(z.crc32(d))])}
const bell=t=>Math.exp(-t*t)
function render(edge){
const w=edge?Math.round(edge*.79):224,h=w*2
const base=edge?path.resolve(__dirname,'../../outputs/Relay/materials'):__dirname
const file=name=>path.join(base,(edge?edge+'-':'')+name+'.png')
fs.mkdirSync(base,{recursive:true})
const stamp=fs.statSync(__filename).mtimeMs
if(['lens','bloom','contact0','contact1'].map(file).every(f=>fs.existsSync(f)&&fs.statSync(f).mtimeMs>=stamp))return
for(let receiver of [0,1]){
 const raw=Buffer.alloc(h*(w*4+1))
 for(let j=0;j<h;j++)for(let i=0;i<w;i++){
 const x=i/(w-1), y=j*2/(h-1)-1
 let a=0,r=0,g=0,b=0
 function glow(col,k){let v=Math.min(1,k);r=r*(1-v)+col[0]*v;g=g*(1-v)+col[1]*v;b=b*(1-v)+col[2]*v;a=a*(1-v)+v}
 glow([235,129,106],.28*bell(x/.63)*bell(y/.65))
 glow([255,133,77],(receiver?.75:.62)*bell((x-(receiver?.18:0))/.37)*bell((y+.12)/.4))
 glow([255,147,121],.72*bell(x/.235)*bell((y+.23)/.25))
 glow(receiver?[248,137,92]:[255,55,147],.91*bell((x-.08)/.31)*bell((y-.25)/.305))
 glow([130,168,255],.39*bell(x/.29)*bell((y+.56)/.18))
 glow(receiver?[112,236,248]:[153,130,244],.54*bell(x/.2)*bell((y-.5)/.25))
 const waist=.105+.052*bell(y/.14)
 glow(receiver?[123,221,247]:[255,187,230],.86*bell(x/waist)*bell(y/.4))
 glow([255,250,241],.96*bell(x/(.047+.03*bell(y/.19)))*bell(y/.33))
 glow([255,255,255],.84*bell(x/.014)*bell(y/.29))
 let p=j*(w*4+1)+i*4+1
 raw[p]=Math.round(r/a);raw[p+1]=Math.round(g/a);raw[p+2]=Math.round(b/a);raw[p+3]=Math.round(255*a*Math.min(1,(1-x)*5,(1-Math.abs(y))*5))
 }
 for(let j=0;j<h;j++){
 const base=j*(w*4+1);raw[base]=1
 for(let k=4*w;k>4;k--)raw[base+k]-=raw[base+k-4]
 }
 fs.writeFileSync(file('contact'+receiver),Buffer.concat([Buffer.from('89504e470d0a1a0a','hex'),chunk('IHDR',Buffer.concat([int(w),int(h),Buffer.from([8,6,0,0,0])])),chunk('IDAT',z.deflateSync(raw)),chunk('IEND',Buffer.alloc(0))]))
}

// A single translucent dome. The curvature, dispersion and light vary with azimuth.
// Bake the soft refraction mask and light at build time, not on the first press.
for(const mask of [false,true]){
 const n=edge||384,stride=n*4+1,raw=Buffer.alloc(n*stride)
 for(let j=0;j<n;j++)for(let i=0;i<n;i++){
  const x=(2*i+1)/n-1,y=(2*j+1)/n-1,t=Math.atan2(y,x)
  const radius=Math.hypot(x,y),r=radius/(1+.033*Math.sin(3*t+.45)+.022*Math.sin(2*t-.6)+.012*Math.cos(5*t))
  const v=t+.52*(r-.65),caustic=(angle,width)=>bell(2*Math.sin(.5*(v-angle))/width)
  const slope=.647+.023*Math.cos(2*v+.65)
  const face=bell((r-slope)/(.174+.045*Math.sin(v-.28)))
  const mist=bell((r-.57)/.295),lip=bell((r-slope-.044)/.072)
  const fade=Math.min(1,Math.max(0,(1-radius)/.165))
  const k=j*stride+i*4+1
  if(mask){
   raw[k]=raw[k+1]=raw[k+2]=255
   raw[k+3]=Math.round(255*fade*Math.min(1,Math.sqrt(face*.78+mist*.39)))
   continue
  }
  let a=0,c=[0,0,0]
  function scatter(rgb,f){
   for(let l=0;l<3;l++)c[l]+=rgb[l]*f
   a+=f
  }
  scatter([151,155,211],.09*mist)
  scatter([225,230,255],.073*face)
  scatter([246,164,208],(.32*face+.105*mist)*caustic(-1.08,.82))
  scatter([253,176,131],(.39*face+.11*mist)*caustic(.06,.56))
  scatter([143,121,249],(.28*face+.13*mist)*caustic(.77,.53))
  scatter([90,209,255],(.34*face+.09*mist)*caustic(1.63,.7))
  scatter([255,194,145],(.36*face+.18*mist)*caustic(2.77,.62))
  scatter([141,173,255],(.35*face+.16*mist)*caustic(-2.57,.59))
  scatter([255,251,241],lip*(.42*caustic(-2.26,.57)+.35*caustic(.18,.4)+.17*caustic(2.65,.41)))
  scatter([255,255,255],.11*bell((r-.485)/.16)*caustic(-2.18,.65))
  for(let l=0;l<3;l++)raw[k+l]=Math.round(c[l]/a)
  raw[k+3]=Math.round(255*(1-Math.exp(-a))*fade)
 }
 for(let j=0;j<n;j++){
  const base=j*stride;raw[base]=1
  for(let k=4*n;k>4;k--)raw[base+k]-=raw[base+k-4]
 }
 fs.writeFileSync(file(mask?'lens':'bloom'),Buffer.concat([Buffer.from('89504e470d0a1a0a','hex'),chunk('IHDR',Buffer.concat([int(n),int(n),Buffer.from([8,6,0,0,0])])),chunk('IDAT',z.deflateSync(raw)),chunk('IEND',Buffer.alloc(0))]))
}


}
for(const edge of [0,720,1080,1220,1440])render(edge)

