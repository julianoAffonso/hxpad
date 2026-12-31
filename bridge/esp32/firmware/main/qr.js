// A QR code for a short text: bytes, error correction level L, versions 1 to 5 (up to 106 bytes). The same steps as HXpad's own
// Qr.kt. qrSvg(text) gives an <svg> as text, black on white with its quiet border, or "" when the text is too long.
function qrModules(text){
 var D=[19,34,55,80,108],E=[7,10,15,20,26],b=new TextEncoder().encode(text),v=D.findIndex(function(d){return b.length<=d-2});if(v<0)return null;
 var data=new Array(D[v]).fill(0),bit=0,put=function(x,n){for(var i=n-1;i>=0;i--){if(x>>i&1)data[bit>>3]|=0x80>>(bit&7);bit++}};
 put(4,4);put(b.length,8);b.forEach(function(x){put(x,8)});for(var s=bit+11>>3,i=s;i<data.length;i++)data[i]=(i-s)%2?0x11:0xEC;
 function mul(a,c){var z=0;for(var i=7;i>=0;i--){z=z<<1^(z>>7)*0x11D;z^=(c>>i&1)*a}return z}
 var g=new Array(E[v]).fill(0),root=1,k=E[v];g[k-1]=1;
 for(i=0;i<k;i++){for(var j=0;j<k;j++){g[j]=mul(g[j],root);if(j+1<k)g[j]^=g[j+1]}root=mul(root,2)}
 var rem=new Array(k).fill(0);data.forEach(function(d){var f=d^rem.shift();rem.push(0);g.forEach(function(q,j){rem[j]^=mul(q,f)})});
 var w=data.concat(rem),n=21+4*v,m=[],fix=[];for(i=0;i<n;i++){m.push(new Array(n).fill(false));fix.push(new Array(n).fill(false))}
 function set(x,y,on){if(x>=0&&y>=0&&x<n&&y<n){m[y][x]=!!on;fix[y][x]=true}}
 function format(mask,to){var d=8|mask,r=d;for(var i=0;i<10;i++)r=r<<1^(r>>9)*0x537;var f=(d<<10|r)^0x5412,q=function(i){return f>>i&1};
  for(i=0;i<6;i++)to(8,i,q(i));to(8,7,q(6));to(8,8,q(7));to(7,8,q(8));for(i=9;i<15;i++)to(14-i,8,q(i));for(i=0;i<8;i++)to(n-1-i,8,q(i));for(i=8;i<15;i++)to(8,n-15+i,q(i));to(8,n-8,1)}
 for(i=0;i<n;i++){set(6,i,i%2==0);set(i,6,i%2==0)}
 [[3,3],[n-4,3],[3,n-4]].forEach(function(c){for(var y=-4;y<5;y++)for(var x=-4;x<5;x++){var o=Math.max(Math.abs(x),Math.abs(y));set(c[0]+x,c[1]+y,o!=2&&o!=4)}});
 if(v)for(var y=-2;y<3;y++)for(var x=-2;x<3;x++)set(n-7+x,n-7+y,Math.max(Math.abs(x),Math.abs(y))!=1);
 format(0,set);
 for(var r=n-1,p=0;r>=1;r-=2){if(r==6)r=5;for(var t=0;t<n;t++)for(j=0;j<2;j++){x=r-j;y=(r+1&2)==0?n-1-t:t;if(!fix[y][x]&&p<w.length*8){m[y][x]=!!(w[p>>3]>>7-(p&7)&1);p++}}}
 var F=[1,0,1,1,1,0,1,0,0,0,0].join(""),G=F.split("").reverse().join(""),best=null,low=1e9;
 for(var a=0;a<8;a++){var c=m.map(function(l,y){return l.map(function(on,x){if(fix[y][x])return on;
   var h=[(x+y)%2,y%2,x%3,(x+y)%3,((x/3|0)+(y>>1))%2,x*y%2+x*y%3,(x*y%2+x*y%3)%2,((x+y)%2+x*y%3)%2][a]==0;return on!=h})});
  format(a,function(x,y,on){c[y][x]=!!on});
  var pen=0,darks=0;for(var l=0;l<2*n;l++){var u="";for(i=0;i<n;i++)u+=(l<n?c[l][i]:c[i][l-n])?1:0;
   (u.match(/0{5,}|1{5,}/g)||[]).forEach(function(z){pen+=z.length-2});for(i=0;i+11<=n;i++){var e=u.substr(i,11);if(e==F||e==G)pen+=40}if(l<n)darks+=u.split("1").length-1}
  for(y=0;y<n-1;y++)for(x=0;x<n-1;x++)if(c[y][x]==c[y][x+1]&&c[y][x]==c[y+1][x]&&c[y][x]==c[y+1][x+1])pen+=3;
  pen+=10*(Math.abs(darks*20-n*n*10)/(n*n)|0);if(pen<low){low=pen;best=c}}
 return best}
function qrSvg(text){var m=qrModules(text);if(!m)return"";var n=m.length+8,d="";m.forEach(function(l,y){l.forEach(function(on,x){if(on)d+="M"+(x+4)+" "+(y+4)+"h1v1h-1z"})});
 return'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 '+n+" "+n+'" shape-rendering="crispEdges"><path fill="#fff" d="M0 0h'+n+"v"+n+"H0z\"/><path fill=\"#000\" d=\""+d+'"/></svg>'}
// what the board's two codes say: its own Wi-Fi, for the device's camera, and HXpad's pairing link
function qrWifi(name,code){return"WIFI:T:WPA;S:"+name+";P:"+code.replace(/-/g,"")+";;"}
function qrPair(code){return"hxpad://bridge?a=192.168.4.1&c="+code}
