package com.novamonitor.ui

/**
 * Interface do app (HTML/CSS/JS) exibida na WebView da MainActivity.
 *
 * Extraída sem nenhuma alteração do antigo MainActivity.kt monolítico.
 * A página fala com o Android pela ponte `AndroidApp` (ver MainActivity.AppBridge):
 * getConfig(), login(), logout(), getState(), getHistory(), setThemeMode()
 * e toggleFullscreen().
 */
internal val HTML_UI = """<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,user-scalable=no">
<title>Nova Monitor</title>
<style>
:root{color-scheme:light dark;--bg:#f1f4ee;--card:#fff;--ink:#16231a;--mute:#6a7a6f;--line:#e0e6dc;--track:#e8ede5;--ok:#3f9a45;--warn:#d89a14;--hot:#d5463d;--cpu:#2f7d4a;--gpu:#3b6fb6;--memory:#c77d1a;--case:#7b6aa8}
@media(prefers-color-scheme:dark){:root{--bg:#111712;--card:#192019;--ink:#e8efe9;--mute:#8a998e;--line:#27322a;--track:#243027;--cpu:#5cc27e;--gpu:#6fa0e6;--memory:#e3a24a;--case:#a695d6}}
html[data-theme="dark"]{--bg:#111712;--card:#192019;--ink:#e8efe9;--mute:#8a998e;--line:#27322a;--track:#243027;--cpu:#5cc27e;--gpu:#6fa0e6;--memory:#e3a24a;--case:#a695d6;color-scheme:dark}
html[data-theme="light"]{--bg:#f1f4ee;--card:#fff;--ink:#16231a;--mute:#6a7a6f;--line:#e0e6dc;--track:#e8ede5;--cpu:#2f7d4a;--gpu:#3b6fb6;--memory:#c77d1a;--case:#7b6aa8;color-scheme:light}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.45 system-ui,sans-serif}
.wrap{max-width:980px;margin:0 auto;padding:18px 14px 40px}
header{display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin-bottom:16px}
h1{font-size:20px;font-weight:600;margin:0;margin-right:auto}
.pill{display:inline-flex;align-items:center;gap:8px;padding:5px 12px;border-radius:99px;background:var(--card);border:1px solid var(--line);font-size:13px;color:var(--mute)}
.pill i{width:8px;height:8px;border-radius:50%;background:var(--hot)}
.pill.on i{background:var(--ok)}
button,select{font:inherit;font-size:13px;padding:6px 12px;border-radius:99px;border:1px solid var(--line);background:var(--card);color:var(--ink)}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(155px,1fr));gap:10px}
.card{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:14px 16px}
.name{display:flex;align-items:center;gap:8px;color:var(--mute);font-size:13px}
.name i{width:10px;height:10px;border-radius:3px;background:var(--c)}
.val{font-size:36px;font-weight:600;margin:4px 0 2px;font-variant-numeric:tabular-nums}
.val small{font-size:16px;color:var(--mute);margin-left:2px}
.st{font-size:12.5px;color:var(--mute);min-height:18px}
.st.warn{color:var(--warn)}.st.hot{color:var(--hot)}
.bar{position:relative;height:8px;border-radius:99px;background:var(--track);margin:10px 0 6px}
.bar b{position:absolute;inset:0 auto 0 0;border-radius:99px;background:var(--ok);transition:width .5s}
.bar.warn b{background:var(--warn)}.bar.hot b{background:var(--hot)}
.bar u{position:absolute;top:-3px;bottom:-3px;width:2px;background:var(--mute);opacity:.55}
.lim{display:flex;justify-content:space-between;font-size:11.5px;color:var(--mute);min-height:16px}
.rng{font-size:11.5px;color:var(--mute);margin-top:4px;min-height:16px}
section.card{margin-top:12px}
h2{font-size:15px;font-weight:600;margin:0 0 10px}
.ctl{display:flex;gap:6px;flex-wrap:wrap;align-items:center;margin-bottom:8px}
.legend{display:flex;gap:12px;flex-wrap:wrap;font-size:12.5px;color:var(--mute);margin-bottom:6px}
.legend span{display:inline-flex;align-items:center;gap:5px}.legend i{width:12px;height:3px;border-radius:2px;background:var(--c)}
#hov{font-size:12px;color:var(--mute);min-height:18px;margin-bottom:4px;font-variant-numeric:tabular-nums}
svg{width:100%;height:auto;display:block;touch-action:pan-y}
.mem{display:flex;justify-content:space-between;font-size:13px;color:var(--mute)}
.mem + .bar{margin:8px 0}.mem b{color:var(--ink)}
.gr{display:grid;grid-template-columns:1fr auto;gap:4px 12px;font-size:13px;padding:8px 0;border-top:1px solid var(--line)}
.gr span:nth-child(2){color:var(--mute);font-variant-numeric:tabular-nums}
#err{display:none;margin-bottom:12px;padding:12px 14px;border-radius:12px;background:var(--card);border:1px solid var(--hot);color:var(--hot);font-size:13.5px}
#login{display:none;position:fixed;inset:0;background:var(--bg);align-items:center;justify-content:center;padding:20px;z-index:5}
#login form{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:22px;width:100%;max-width:340px;display:grid;gap:12px}
#login h2{margin:0;font-size:18px}#login p{margin:0;color:var(--mute);font-size:13px}
#login input{font:inherit;padding:10px 12px;border-radius:10px;border:1px solid var(--line);background:var(--bg);color:var(--ink)}
#lerr{color:var(--hot);font-size:13px;min-height:18px}
#login .go{background:var(--ok);border-color:var(--ok);color:#fff;padding:10px;border-radius:10px;font-size:14px;font-weight:600}
.now{font-size:13px;color:var(--mute);font-weight:400;margin-left:8px}
</style></head><body><div class="wrap">
<header><h1>Nova Monitor</h1><span class="pill" id="pill"><i></i><span id="ptxt">Conectando…</span></span><button id="unit">°C</button><button id="fs">Tela cheia</button><button id="theme" title="Alternar tema claro/escuro">🌙</button><button id="out">Sair</button></header>
<div id="err"></div>
<div class="grid" id="grid"></div>
<section class="card"><h2>Histórico<span class="now" id="game"></span></h2>
<div class="ctl"><select id="win"><option value="300">5 min</option><option value="900">15 min</option><option value="3600">1 h</option><option value="21600">6 h</option><option value="86400">24 h</option><option value="604800">7 dias</option></select><button id="bk">◀</button><button id="fw">▶</button><button id="lv" style="display:none">Ao vivo</button></div>
<div class="legend" id="legend"></div><div id="hov"></div><svg id="chart" viewBox="0 0 800 220"></svg></section>
<section class="card" id="gs" style="display:none"><h2>Jogos que mais esquentam (7 dias)</h2><div id="gl"></div></section>
<section class="card"><h2>Memória RAM</h2><div class="mem"><span>Em uso <b id="mu">–</b></span><span>Livre <b id="mf">–</b></span></div><div class="bar"><b id="mb" style="width:0"></b></div></section>
</div>
<div id="login"><form id="lf"><h2>Conectar ao Xbox 360</h2><p>Use "auto" para buscar na rede ou informe o IP do Aurora.</p>
<input id="lip" placeholder="IP ou auto (ex: auto ou 192.168.0.105)" required>
<input id="lu" placeholder="Usuário" required>
<input id="lp" type="password" placeholder="Senha" required>
<div id="lerr"></div><button class="go" type="submit">Conectar</button></form></div>
<script>
const S=[{k:'cpu',n:'Processador'},{k:'gpu',n:'Placa de vídeo'},{k:'memory',n:'Memória'},{k:'case',n:'Placa-mãe'}];
const NAMES={cpu:'CPU',gpu:'GPU',memory:'Mem',case:'Placa'};
let F=localStorage.getItem('f')==='1',st=null;
const $=s=>document.querySelector(s),cv=c=>F?c*1.8+32:c,u=()=>F?'°F':'°C',r=v=>Math.round(v);
const esc=t=>String(t).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
$('#grid').innerHTML=S.map(s=>'<div class="card" style="--c:var(--'+s.k+')" id="c-'+s.k+'"><div class="name"><i></i>'+s.n+'</div><div class="val">–</div><div class="st"></div><div class="bar"><b style="width:0"></b></div><div class="lim"></div><div class="rng"></div></div>').join('');
$('#legend').innerHTML=S.map(s=>'<span style="--c:var(--'+s.k+')"><i></i>'+s.n+'</span>').join('');
$('#unit').onclick=()=>{F=!F;localStorage.setItem('f',F?1:0);if(st)draw(st)};
const gb=b=>(b/1048576).toFixed(0)+' MB';

function draw(d){
 $('#pill').classList.toggle('on',d.online);$('#ptxt').textContent=d.online?'Online':'Offline';
 $('#unit').textContent=u();
 const e=$('#err');e.style.display=d.online?'none':'block';
 if(!d.online)e.textContent='Sem resposta do Nova: '+(d.error||'verifique o IP e se o Aurora está aberto.');
 if(!d.temp)return;
 for(const s of S){
  const v=d.temp[s.k],tg=d.target&&d.target[s.k],mx=d.max&&d.max[s.k],c=$('#c-'+s.k);
  const lo=mx?30:20,hi=mx?mx+6:70,p=Math.max(0,Math.min(1,(v-lo)/(hi-lo)));
  let z='',t=mx?'Normal':'';
  if(mx&&v>=mx-5){z='hot';t='Perto do limite'}else if(tg&&v>=tg){z='warn';t='Ventoinha acelerando'}
  c.querySelector('.val').innerHTML=r(cv(v))+'<small>'+u()+'</small>';
  const q=c.querySelector('.st');q.textContent=t;q.className='st '+z;
  const b=c.querySelector('.bar');b.className='bar '+z;b.querySelector('b').style.width=p*100+'%';
  b.querySelectorAll('u').forEach(x=>x.remove());
  if(mx)for(const m of [tg,mx]){const x=document.createElement('u');x.style.left=(m-lo)/(hi-lo)*100+'%';b.appendChild(x)}
  c.querySelector('.lim').innerHTML=mx?'<span>Alvo '+r(cv(tg))+u()+'</span><span>Máx '+r(cv(mx))+u()+'</span>':'';
  const x=d.stats&&d.stats[s.k];
  c.querySelector('.rng').textContent=x?'24 h: '+r(cv(x[0]))+u()+' a '+r(cv(x[1]))+u():'';
 }
 if(d.mem){$('#mu').textContent=gb(d.mem.used);$('#mf').textContent=gb(d.mem.free);$('#mb').style.width=d.mem.used/d.mem.total*100+'%'}
 $('#game').textContent=d.game?'Agora: '+d.game:'';
 const gs=d.games||[];$('#gs').style.display=gs.length?'':'none';
 $('#gl').innerHTML=gs.map(g=>'<div class="gr"><span>'+esc(g.name)+' ('+r(g.minutes)+' min)</span><span>CPU '+r(cv(g.avgCpu))+'° GPU '+r(cv(g.avgGpu))+'°</span></div>').join('');
 if(END===null)loadChart();else drawChart();
}

let WIN=+localStorage.getItem('win')||900,END=null,pts=[],first=0,srvNow=0,HX=null;
const CH=$('#chart');$('#win').value=String(WIN);
const fmtT=t=>{const d=new Date(t*1000);return(WIN>=86400?d.toLocaleDateString('pt-BR',{day:'2-digit',month:'2-digit'})+' ':'')+d.toLocaleTimeString('pt-BR',{hour:'2-digit',minute:'2-digit'})};

function loadChart(){
 const j=JSON.parse(AndroidApp.getHistory(WIN,END||0,0,400));
 pts=j.points||[];first=j.first||0;srvNow=j.now||0;drawChart();
}
function setEnd(e){e=Math.max(e,first+WIN);END=(!srvNow||e>=srvNow-1)?null:Math.round(e);loadChart()}

function drawChart(){
 const W=800,H=220,L=44,B=22,T=8,R=8;
 $('#lv').style.display=END?'':'none';
 if(pts.length<2){CH.innerHTML='<text x="400" y="110" text-anchor="middle" fill="var(--mute)">Coletando dados…</text>';$('#hov').textContent='';return}
 const t0=pts[0].t,span=Math.max(1,pts[pts.length-1].t-t0),thr=Math.max(90,4*span/(pts.length-1));
 const vals=pts.flatMap(p=>S.map(s=>cv(p[s.k])));
 const lo=Math.floor(Math.min(...vals)/5)*5-5,hi=Math.ceil(Math.max(...vals)/5)*5+5;
 const X=t=>L+(W-L-R)*(t-t0)/span,Y=v=>T+(H-T-B)*(1-(v-lo)/(hi-lo));
 let o='';
 for(let i=0;i<=3;i++){const v=lo+(hi-lo)*i/3,y=Y(v);o+='<line x1="'+L+'" x2="'+(W-R)+'" y1="'+y+'" y2="'+y+'" stroke="var(--line)"/><text x="'+(L-8)+'" y="'+(y+4)+'" text-anchor="end" font-size="11" fill="var(--mute)">'+r(v)+'°</text>'}
 for(const s of S){let cur=[];const segs=[];
  pts.forEach((p,i)=>{if(i&&p.t-pts[i-1].t>thr){segs.push(cur);cur=[]}cur.push(X(p.t).toFixed(1)+','+Y(cv(p[s.k])).toFixed(1))});segs.push(cur);
  for(const c of segs)if(c.length>1)o+='<polyline fill="none" stroke="var(--'+s.k+')" stroke-width="2.5" points="'+c.join(' ')+'"/>'}
 for(let i=0;i<=3;i++){const t=t0+span*i/3,x=L+(W-L-R)*i/3;o+='<text x="'+x+'" y="'+(H-4)+'" font-size="11" text-anchor="'+(i?(i===3?'end':'middle'):'start')+'" fill="var(--mute)">'+(i===3&&!END?'agora':fmtT(t))+'</text>'}
 if(HX!==null&&pts[HX]){const x=X(pts[HX].t).toFixed(1);o+='<line x1="'+x+'" x2="'+x+'" y1="'+T+'" y2="'+(H-B)+'" stroke="var(--ink)" opacity=".35"/>';
  const p=pts[HX];$('#hov').textContent=fmtT(p.t)+' • '+S.map(s=>NAMES[s.k]+' '+r(cv(p[s.k]))+'°').join(' ')+(p.game?' ('+p.game+')':'')}
 else $('#hov').textContent='';
 CH.innerHTML=o;
}

CH.onpointerdown=e=>{if(pts.length<2)return;const rc=CH.getBoundingClientRect(),vx=(e.clientX-rc.left)/rc.width*800,t0=pts[0].t,span=Math.max(1,pts[pts.length-1].t-t0),t=t0+(vx-44)/(800-44-8)*span;
 let b=0,bd=Infinity;for(let i=0;i<pts.length;i++){const d=Math.abs(pts[i].t-t);if(d<bd){bd=d;b=i}}HX=b;drawChart()};
$('#win').onchange=e=>{WIN=+e.target.value;localStorage.setItem('win',WIN);loadChart()};
$('#bk').onclick=()=>setEnd((END||srvNow)-WIN/2);$('#fw').onclick=()=>setEnd((END||srvNow)+WIN/2);
$('#lv').onclick=()=>{END=null;loadChart()};

const cfg=JSON.parse(AndroidApp.getConfig());
let manualTheme=cfg.theme==='light'||cfg.theme==='dark';
function applyTheme(dark){document.documentElement.dataset.theme=dark?'dark':'light';$('#theme').textContent=dark?'☀️':'🌙'}
applyTheme(!!cfg.dark);
matchMedia('(prefers-color-scheme: dark)').addEventListener('change',e=>{if(!manualTheme)applyTheme(e.matches)});
$('#theme').onclick=()=>{manualTheme=true;applyTheme(AndroidApp.setThemeMode(document.documentElement.dataset.theme==='dark'?'light':'dark'))};
$('#fs').onclick=()=>{const fs=AndroidApp.toggleFullscreen();$('#fs').textContent=fs?'Sair da tela cheia':'Tela cheia'};
$('#lip').value=cfg.ip;$('#lu').value=cfg.user;
const LG=$('#login');
if(!cfg.logged)LG.style.display='flex';
$('#lf').onsubmit=e=>{e.preventDefault();$('#lerr').textContent='Conectando...';
 setTimeout(()=>{
  const res=JSON.parse(AndroidApp.login($('#lip').value,$('#lu').value,$('#lp').value));
  if(res.ok){$('#lp').value='';LG.style.display='none';tick()}else $('#lerr').textContent=res.error;
 },50);
};
$('#out').onclick=()=>{AndroidApp.logout();st=null;LG.style.display='flex'};
function tick(){if(LG.style.display==='flex')return;st=JSON.parse(AndroidApp.getState());draw(st)}
tick();setInterval(tick,2000);
</script></body></html>"""
