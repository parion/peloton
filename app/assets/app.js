'use strict';
const $=s=>document.querySelector(s), B=window.Bike;
const J=s=>{try{return JSON.parse(s)}catch(e){return null}}, esc=s=>String(s).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
const mmss=s=>{s=Math.max(0,Math.round(s));const h=s/3600|0,m=(s/60|0)%60,x=String(s%60).padStart(2,'0');return h?`${h}:${String(m).padStart(2,'0')}:${x}`:`${m}:${x}`};
const ZC=['#a9afac','#2fa69a','#7db343','#ffb000','#f5862e','#e3402b','#8e5bd0'], ZN=['Easy','Endurance','Tempo','Threshold','Hard','Very hard','All out'];
const zone=(w,f)=>f?[.55,.75,.9,1.05,1.2,1.5].findIndex(x=>w/f<=x):-1, zc=(w,f)=>{if(!f)return'#a9afac';const z=zone(w,f);return ZC[z<0?6:z]};
/* heart-rate zones by % of max HR */
const HZC=[ZC[1],ZC[2],ZC[3],ZC[4],ZC[5]], HZN=['Recovery','Endurance','Tempo','Threshold','Max'];
const hzone=(b,m)=>b&&m?[.6,.7,.8,.9,9].findIndex(x=>b/m<=x):-1, hzc=(b,m)=>{const z=hzone(b,m);return z<0?'':HZC[z]};

/* Workouts: [seconds, % of FTP at start, % at end, cadence, cue] */
const rep=(n,...s)=>Array.from({length:n},()=>s).flat();
const W=[
 {name:'Red rock ridges',sub:'Four climbs at threshold',s:[[300,45,75,85,'Warm up'],...rep(4,[240,96,100,85,'Climb'],[120,50,50,90,'Roll down']),[240,60,40,85,'Cool down']]},
 {name:'Canyon sprints',sub:'Short, hard, plenty of rest',s:[[360,45,78,90,'Warm up'],...rep(8,[20,165,165,110,'Sprint'],[100,48,48,85,'Breathe']),[240,55,40,85,'Cool down']]},
 {name:'Long road',sub:'Steady endurance',s:[[300,45,65,85,'Warm up'],[600,68,68,88,'Settle in'],[600,72,72,90,'Hold steady'],[600,68,75,90,'Bring it home'],[300,60,40,85,'Cool down']]},
 {name:'Switchbacks',sub:'Tempo with surges',s:[[300,45,75,85,'Warm up'],...rep(5,[180,85,85,80,'Tempo'],[45,118,118,95,'Surge'],[75,55,55,90,'Ease off']),[240,60,40,85,'Cool down']]},
 {name:'Sunrise spin',sub:'Recovery, keep it light',s:[[300,38,50,88,'Loosen up'],[600,52,52,92,'Light and quick'],[300,50,38,88,'Wind down']]},
 {name:'FTP test',sub:'20 minutes, best steady effort',test:[300,1200],s:[[300,45,75,88,'Warm up'],[1200,100,100,90,'Best effort you can hold'],[300,50,40,85,'Cool down']]}];
const len=w=>w.s.reduce((a,x)=>a+x[0],0);

/* Riders live on the bike and are added, renamed and removed on screen. setup.js can supply the first ones. */
const SETUP=window.SETUP||{}, MAXR=8, NOBODY={id:'',name:'Rider',photo:''}, FACE=['#7c827f','#35a596','#8f6bd6','#d9527c','#4d86c9','#b9862a','#6f9a3a','#a65b4a'];
const initials=u=>{const n=u.name.trim().split(/\s+/),t=((n[0]||'?')[0]+(n[1]||'').slice(0,1)).toUpperCase(),i=Math.max(0,USERS.indexOf(u));return 'data:image/svg+xml,'+encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><rect width="100" height="100" fill="${FACE[i%FACE.length]}"/><text x="50" y="65" font-family="sans-serif" font-weight="600" font-size="40" fill="#fff" text-anchor="middle">${esc(t)}</text></svg>`)};
let USERS=J(B.pref('riders'))||[];
const saveRiders=()=>B.setPref('riders',JSON.stringify(USERS.map(({id,name,file})=>({id,name,file}))));
const loadPhoto=u=>u.photo=B.photo(u.id)||u.file||initials(u);
if(!USERS.length&&(SETUP.riders||[]).length){USERS=SETUP.riders.slice(0,MAXR).filter(r=>r.name).map((r,i)=>({id:'r'+(i+1),name:String(r.name).slice(0,14),file:r.photo||''}));saveRiders()}
[NOBODY,...USERS].forEach(loadPhoto);
/* Bike fit: per-rider seat & handlebar settings, on the Peloton Bike+ scales.
   [prefKey, label, scale (array of marks on the bike), first-tap default] */
const nums=(a,b)=>Array.from({length:b-a+1},(_,i)=>''+(a+i));
const alpha=(a,b)=>{const s=a.charCodeAt(0);return Array.from({length:b.charCodeAt(0)-s+1},(_,i)=>String.fromCharCode(s+i))};
const FIT=[['seatH','Seat height',nums(1,41),'20'],['seatF','Seat fwd / back',alpha('A','P'),'H'],['barH','Handlebars',alpha('A','O'),'H']];
const fitv=(k,scale)=>{const v=B.pref(k+'_'+user);return v&&scale.indexOf(v)>=0?v:null};
let shown='';let user=B.pref('user');if(!USERS.some(u=>u.id===user)){user=USERS.length?USERS[0].id:'';B.setPref('user',user)}
const U=()=>USERS.find(u=>u.id===user)||USERS[0]||NOBODY;
let ftp=+B.pref('ftp_'+user)|| +B.pref('ftp')||0, kg=+B.pref('kg_'+user)|| +B.pref('kg')||79.4, hrMax=+B.pref('hrmax_'+user)||190, screen='home', S={live:false}, trace=[], plan=[], lastT=-1, lastStep=-1, apps=[];
const pushDefaults=()=>B.defaults(JSON.stringify({name:'Free ride',ftp,kg,user}));
/* A new weight came in from the phone. */
window.weighed=()=>{kg=+B.pref('kg_'+user)||kg;pushDefaults()};
function switchUser(id){user=id;B.setPref('user',id);ftp=+B.pref('ftp_'+user)|| +B.pref('ftp')||0;kg=+B.pref('kg_'+user)|| +B.pref('kg')||79.4;hrMax=+B.pref('hrmax_'+user)||190;pushDefaults();home();}

/* ---- progress stats (per rider) ---- */
const DAY=864e5, dkey=t=>{const d=new Date(t);return d.getFullYear()+'-'+d.getMonth()+'-'+d.getDate()};
const uRides=u=>(J(B.rides())||[]).filter(x=>x.user===u&&!x.sim);
/* start of the calendar day n days before today */
const dayAgo=n=>{const d=new Date();return new Date(d.getFullYear(),d.getMonth(),d.getDate()-n).getTime()};
const kcalOf=r=>r.reduce((a,x)=>a+(+x.kcal||0),0), cal=v=>Math.round(v).toLocaleString('en-US');
const week=(u,skip)=>{const r=uRides(u).filter(x=>x.id>=dayAgo(6)&&x.id!==skip);return{kcal:kcalOf(r),n:r.length,min:Math.round(r.reduce((a,x)=>a+x.t,0)/60),kj:Math.round(r.reduce((a,x)=>a+x.kj,0))}};
const goalOf=u=>+B.pref('goal_'+u)||4;
const streakOf=u=>window.PelotonOS?PelotonOS.streak(u):0;   // streak.ts
const openRide=id=>{const o=J(B.ride(''+id));if(o)summary(o)};
/* records: [rideKey, label, format] */
const REC=[['t','Longest ride',v=>mmss(v)],['kcal','Most calories',v=>cal(v)+' cal'],['avgW','Best avg watts',v=>Math.round(v)+' W'],['maxW','Peak watts',v=>Math.round(v)+' W'],['m','Farthest',v=>(v/1609.34).toFixed(1)+' mi'],['maxHr','Peak heart rate',v=>v?Math.round(v)+' bpm':'\u2014']];
const bestRide=(r,k)=>r.reduce((a,x)=>((+x[k]||0)>(+a[k]||0)?x:a),r[0]);
const prNow=o=>{const r=uRides(o.user).filter(x=>x.id!==o.id);if(!r.length)return[];const prev=k=>r.reduce((m,x)=>Math.max(m,+x[k]||0),0);return REC.filter(([k])=>(+o[k]||0)>prev(k)).map(([,label])=>label)};
/* calories by day, 7-day block and month; the last bar is always the current one */
let calTab='d',calPick=-1,photoWait=0;
function calBars(r){
  const sum=(a,b)=>kcalOf(r.filter(x=>x.id>=a&&x.id<b)),md=t=>new Date(t).toLocaleDateString([], {month:'short',day:'numeric'}),n=new Date();
  if(calTab==='d')return Array.from({length:14},(_,k)=>{const i=13-k,a=dayAgo(i);return{v:sum(a,dayAgo(i-1)),x:i?new Date(a).toLocaleDateString([], {weekday:'narrow'}):'Today',name:i?new Date(a).toLocaleDateString([], {weekday:'long',month:'short',day:'numeric'}):'Today'}});
  if(calTab==='w')return Array.from({length:10},(_,k)=>{const i=9-k,a=dayAgo(i*7+6),b=dayAgo(i*7-1);return{v:sum(a,b),x:i?md(a):'Last 7',name:i?md(a)+' to '+md(dayAgo(i*7)):'Last 7 days'}});
  return Array.from({length:12},(_,k)=>{const i=11-k,a=new Date(n.getFullYear(),n.getMonth()-i,1),b=new Date(n.getFullYear(),n.getMonth()-i+1,1);return{v:sum(+a,+b),x:a.toLocaleDateString([], {month:'short'}),name:a.toLocaleDateString([], {month:'long',year:'numeric'})}})}
function calCard(){const r=uRides(user),n=new Date(),since=t=>cal(kcalOf(r.filter(x=>x.id>=t))),b=calBars(r),mx=Math.max(1,...b.map(x=>x.v)),p=calPick<0||calPick>=b.length?b.length-1:calPick;
  return `<div class="pcard full" id="calCard"><div class="calhead"><h2>Calories burned riding</h2><div class="seg" role="group" aria-label="Show calories by">${[['d','Days'],['w','Weeks'],['m','Months']].map(([k,t])=>`<button data-cal="${k}" aria-pressed="${calTab===k}">${t}</button>`).join('')}</div></div>`
   +`<div class="caltiles"><div><b>${since(dayAgo(0))}</b><span>today</span></div><div><b>${since(dayAgo(6))}</b><span>last 7 days</span></div><div><b>${since(+new Date(n.getFullYear(),n.getMonth(),1))}</b><span>this month</span></div><div><b>${since(+new Date(n.getFullYear(),0,1))}</b><span>this year</span></div></div>`
   +`<p class="calpick">${esc(b[p].name)}: ${b[p].v?cal(b[p].v)+' cal':'no rides'}</p><div class="calbars">${b.map((x,i)=>`<button data-bar="${i}" class="${i===p?'on':''}" aria-label="${esc(x.name)}, ${cal(x.v)} calories"><span class="col"><i style="--i:${i};height:${x.v?Math.max(3,x.v/mx*100).toFixed(1):0}%"></i></span><em>${esc(x.x)}</em></button>`).join('')}</div>`
   +(B.pref('sex_'+user)?'':`<button class="calset" data-do="you">Choose male or female for ${esc(U().name)} to make these more accurate</button>`)+`</div>`}
const calDraw=()=>{$('#calCard').outerHTML=calCard()};
const byId=id=>USERS.find(u=>u.id===id)||USERS[0]||NOBODY, others=()=>USERS.filter(u=>u.id!==user), shortDay=t=>new Date(t).toLocaleDateString([], {month:'short',day:'numeric'});

/* ---- weekly crown: furthest through your own goal, then most minutes ---- */
const CROWN='<svg class="crown" viewBox="0 0 40 28" aria-hidden="true"><path d="M4 25 L2 7 L12 14 L20 2 L28 14 L38 7 L36 25 Z"/></svg>';
function leader(skip){if(B.pref('crown')!=='on')return '';const a=USERS.map(u=>{const w=week(u.id,skip);return{id:u.id,n:w.n,p:w.n/goalOf(u.id),min:w.min}}).filter(x=>x.n).sort((x,y)=>y.p-x.p||y.min-x.min);
  return USERS.length<2||!a.length||(a[1]&&a[0].p===a[1].p&&a[0].min===a[1].min)?'':a[0].id}
/* photo in a ring that fills toward that rider's weekly goal */
function face(u,w,lead,cls){const f=Math.min(1,w.n/goalOf(u.id)),c=cheers(u.id);
  return `<div class="face ${cls||''}"><svg viewBox="0 0 76 76" aria-hidden="true"><circle cx="38" cy="38" r="35" class="rbg"/>${f?`<circle cx="38" cy="38" r="35" class="rfg" pathLength="100" stroke-dasharray="${(f*100).toFixed(1)} 100"/>`:''}</svg><img class="av" src="${u.photo}" alt="">${lead===u.id?CROWN:''}${c.length&&u.id!==user?`<span class="mail">${c[c.length-1].e}</span>`:''}</div>`}
/* ---- rider profile ---- */
function profileSheet(id){if(id!==user)cheerTo=id;const u=byId(id),me=id===user,w=week(id),g=goalOf(id),st=streakOf(id),r=uRides(id),lead=leader(),days=new Set(r.map(x=>dkey(x.id)));
  const recs=r.length?`<div class="pfrec">${REC.map(([k,label,fmt])=>{const b=bestRide(r,k);return `<button class="press" data-ride="${b.id}"><span>${label}</span><b>${fmt(+b[k]||0)}</b><em>${b[k]>0?shortDay(b.id):'No readings yet'}</em></button>`}).join('')}</div>`:`<p style="margin:22px 0 0">No rides yet. The first one sets every record.</p>`;
  sheet(`<div class="pf">${face(u,w,lead,'xl')}<div><h2>${esc(u.name)}</h2><p>${lead===id?'Wearing the crown this week':w.n>=g?'Weekly goal done':`${w.n} of ${g} rides this week`}</p><div class="dots">${Array.from({length:7},(_,k)=>{const t=dayAgo(6-k);return `<i class="${days.has(dkey(t))?'on':''}"><em>${new Date(t).toLocaleDateString([], {weekday:'narrow'})}</em></i>`}).join('')}</div></div></div>`
   +`<div class="caltiles pft"><div><b>${w.min}</b><span>min this week</span></div><div><b>${cal(w.kcal)}</b><span>cal this week</span></div><div><b>${st}</b><span>day streak</span></div><div><b>${r.length}</b><span>rides so far</span></div></div>${recs}`
   +`<div class="row">${me?`<button class="btn main" data-do="free">Start ride</button><button class="btn" data-do="race">Race a ride</button><button class="btn" data-do="you">Settings</button>`:`<button class="btn main" data-rideas="${id}">Ride as ${esc(u.name)}</button><button class="btn" data-do="cheer">Send a cheer</button>`}<button class="btn" data-do="close">Close</button></div>`,true)}

/* ---- cheers: left for the other rider, shown when that rider gets on ---- */
const CHEERS=[['\u{1F525}',"You're on fire"],['\u{1F4AA}','Keep pushing'],['\u{1F44F}','Nice ride'],['\u2764\uFE0F','Proud of you'],['\u{1F634}','Your bike misses you']];
const cheers=id=>{const a=J(B.pref('cheer_'+id)||'[]');return Array.isArray(a)?a.filter(c=>USERS.some(u=>u.id===c.from)):[]};
let cheerOpen='',cheerTo='';
function cheerSheet(){const to=others().find(u=>u.id===cheerTo)||others()[0],b=rivals(user)[0];if(!to)return;cheerTo=to.id;
  sheet(`<h2>Cheer ${esc(to.name)} on</h2><p>It pops up the next time ${esc(to.name)} gets on.</p><div class="cheers">${CHEERS.map(([e,t],i)=>`<button class="press" data-cheer="${i}"><b>${e}</b><span>${t}</span></button>`).join('')}${b?`<button class="press" data-cheer="dare"><b>\u{1F608}</b><span>Beat this: ${(b.o.m/1609.34).toFixed(1)} mi in ${mmss(b.o.t)}</span></button>`:''}</div><div class="row"><button class="btn" data-do="close">Cancel</button></div>`)}
function sendCheer(k){const to=byId(cheerTo),b=rivals(user)[0];let c;
  if(k==='dare'){if(!b)return;c={e:'\u{1F608}',t:`Beat this: ${(b.o.m/1609.34).toFixed(1)} mi in ${mmss(b.o.t)}`,race:b.o.id}}else c={e:CHEERS[+k][0],t:CHEERS[+k][1]};
  B.setPref('cheer_'+to.id,JSON.stringify([...cheers(to.id),{...c,from:user,at:Date.now()}].slice(-4)));
  if(screen==='home')home();
  sheet(`<div class="cheerpop"><div class="big">${c.e}</div><h2>Sent to ${esc(to.name)}</h2><p>It's waiting on ${esc(to.name)}'s photo.</p></div><div class="row"><button class="btn main" data-do="close">Done</button></div>`)}
function showCheers(){const a=cheers(user);if(!a.length)return false;const f=byId(a[a.length-1].from);cheerTo=f.id;const dare=a.find(c=>c.race&&ghost(c.race));
  sheet(`<div class="cheerpop"><img class="av" src="${f.photo}" alt=""><h2>${esc(f.name)} left you ${a.length>1?a.length+' cheers':'a cheer'}</h2>${a.map(c=>`<div class="line"><b>${esc(c.e)}</b><span>${esc(c.t)}</span></div>`).join('')}</div><div class="row">${dare?`<button class="btn main" data-race="${dare.race}">Race it</button><button class="btn" data-do="free">Start ride</button>`:'<button class="btn main" data-do="free">Start ride</button>'}<button class="btn" data-do="cheer">Cheer back</button><button class="btn" data-do="close">Close</button></div>`,true);
  cheerOpen=user;rise(a.map(c=>c.e));return true}

/* ---- races: replay a saved ride second by second ---- */
const spdMemo={};
const spd=(p,mass)=>{if(p<=0)return 0;const k=p+'|'+mass;if(spdMemo[k])return spdMemo[k];let lo=0,hi=30;for(let i=0;i<30;i++){const v=(lo+hi)/2;if(.005*mass*9.81*v+.5*1.2*.32*v*v*v>p)hi=v;else lo=v}return spdMemo[k]=lo};
/* metres covered after each second, matched to the distance the ride saved */
function track(o){let m=0;const a=o.w.map(p=>m+=spd(p,(o.kg||79.4)+9)),k=m?o.m/m:0;return a.map(v=>v*k)}
function ghost(id){const o=J(B.ride(''+id));if(!o||!o.w||!o.w.length||!(o.m>0))return null;return{id:o.id,user:o.user,t:o.w.length,m:o.m,at:track(o)}}
/* seconds a track needs to reach distance d */
function timeAt(a,d){if(d<=0)return 0;let lo=0,hi=a.length-1;if(d>=a[hi])return a.length;while(lo<hi){const k=lo+hi>>1;if(a[k]>=d)hi=k;else lo=k+1}const p=lo?a[lo-1]:0;return lo+(a[lo]>p?(d-p)/(a[lo]-p):0)}
const ghostName=(g,u)=>`${g.user===u?(u===user?'your':esc(byId(u).name)+"'s"):esc(byId(g.user).name)+"'s"} ${shortDay(g.id)} ride`;
const secs=v=>{v=Math.round(Math.abs(v));return v<60?v+' sec':mmss(v)};
/* rides worth racing: fastest (10 min or more if there is one) and farthest */
function rivals(u){const r=uRides(u).filter(x=>x.t>=180&&x.m>0);if(!r.length)return[];const l=r.filter(x=>x.t>=600),fast=(l.length?l:r).reduce((a,x)=>x.m/x.t>a.m/a.t?x:a),far=bestRide(r,'m');
  return fast.id===far.id?[{o:fast,k:'fastest and farthest'}]:[{o:fast,k:'fastest'},{o:far,k:'farthest'}]}
function raceSheet(){const rows=[U(),...others()].flatMap(u=>rivals(u.id).map(({o,k})=>`<button class="rv press" data-race="${o.id}"><img class="av" src="${u.photo}" alt=""><div><b>${u.id===user?'Your':esc(u.name)+"'s"} ${k}</b><span>${(o.m/1609.34).toFixed(1)} miles in ${mmss(o.t)}, ${shortDay(o.id)}</span></div></button>`));
  sheet(`<h2>Race a ride</h2><p>First to the finish wins. You ride live and the saved ride replays beside you.</p>${rows.join('')||'<p>Finish a ride of 3 minutes or more and you can race it.</p>'}<div class="row"><button class="btn" data-do="close">Cancel</button></div>`)}
let race=null,raceFor=0;
const raceEnd=(o,g)=>o.m>=g.m?g.t-timeAt(track(o),g.m):null;   // seconds won by; null when the finish was not reached
function raceTick(r){
  if(raceFor!==r.id){raceFor=r.id;const id=B.pref('race_'+r.id);race=id?ghost(id):null}
  if(!race)return;
  const gd=race.at[Math.min(race.t,r.t)-1]||0,f={headline:'',detail:'',field:[{name:race.user===user?shortDay(race.id):byId(race.user).name,gap:gd-r.m}]};
  if(r.m>=race.m){if(race.won==null){const d=J(B.trace());race.won=d?raceEnd(d,race)??0:0;beep(990);setTimeout(()=>beep(1320),180);if(race.won>0)burst(innerWidth/2,innerHeight*.45)}
    f.headline=race.won>0?`You won by ${secs(race.won)}`:race.won<0?`Finished ${secs(race.won)} behind`:'Dead heat';f.detail='Keep riding or end it'}
  else{const gap=timeAt(race.at,r.m)-r.t;f.headline=Math.abs(gap)<1?'Neck and neck':`${secs(gap)} ${gap>0?'ahead':'behind'}`;f.detail=`${((race.m-r.m)/1609.34).toFixed(1)} miles to the finish`}
  return f}

/* ---- celebrations ---- */
const calm=()=>matchMedia('(prefers-reduced-motion:reduce)').matches;
function burst(cx,cy){if(calm())return;const c=document.createElement('canvas');c.className='fx';document.body.append(c);const[x,w,h]=fit(c),t0=performance.now(),col=['#ffb000','#f5862e','#171a19','#ff5440','#3d9bff'];
  const p=Array.from({length:110},(_,i)=>{const a=Math.random()*6.283,v=220+Math.random()*560;return{a:Math.cos(a)*v,b:Math.sin(a)*v-160,s:4+Math.random()*7,c:col[i%5],r:Math.random()*6}});
  (function f(n){const t=(n-t0)/1000;x.clearRect(0,0,w,h);if(t>2){c.remove();return}x.globalAlpha=Math.max(0,1-t/2);for(const q of p){const d=(1-Math.exp(-2.2*t))/2.2;x.save();x.translate(cx+q.a*d,cy+q.b*d+240*t*t);x.rotate(q.r+t*5);x.fillStyle=q.c;x.fillRect(-q.s/2,-q.s/3,q.s,q.s*.66);x.restore()}requestAnimationFrame(f)})(t0)}
function rise(es){if(calm())return;const d=document.createElement('div');d.className='rise';d.innerHTML=Array.from({length:14},(_,i)=>`<i style="left:${4+i*6.8}%;animation-delay:${(i*37%14)*.09}s;font-size:${34+i*17%30}px">${esc(es[i%es.length])}</i>`).join('');document.body.append(d);setTimeout(()=>d.remove(),4600)}
const endParty=()=>{const p=$('#party');p&&p.remove()};
/* the ride that reaches the weekly goal; at most once in any 7 days */
function goalHit(o){const u=o.user,g=goalOf(u);if(week(u).n<g||week(u,o.id).n>=g||+B.pref('party_'+u)>=dayAgo(6))return false;B.setPref('party_'+u,''+Date.now());return true}
function party(id){const u=byId(id),g=goalOf(id),from=(g-1)/g*100;endParty();
  document.body.insertAdjacentHTML('beforeend',`<div id="party" data-do="party"><i class="rays"></i><div class="ppic"><svg viewBox="0 0 76 76" aria-hidden="true"><circle cx="38" cy="38" r="35" class="rbg"/><circle cx="38" cy="38" r="35" class="rfg" pathLength="100" stroke-dasharray="${from} 100"/></svg><img class="av" src="${u.photo}" alt=""></div><h2>Weekly goal done</h2><p>${esc(u.name)}, that's ${g} ride${g>1?'s':''} in 7 days.</p><button class="btn main" data-do="party">See your ride</button></div>`);
  const p=$('#party'),a=p.querySelector('.rfg');setTimeout(()=>a.setAttribute('stroke-dasharray','100 100'),350);
  setTimeout(()=>{if(!p.isConnected)return;p.classList.add('lit');const b=p.querySelector('.ppic').getBoundingClientRect();burst(b.left+b.width/2,b.top+b.height/2);beep(784);setTimeout(()=>beep(988),140);setTimeout(()=>beep(1319),280)},1350)}

/* ---- drawing ---- */
function fit(c){const r=devicePixelRatio||1,w=c.clientWidth,h=c.clientHeight;if(c.width!==Math.round(w*r)){c.width=Math.round(w*r);c.height=Math.round(h*r)}const x=c.getContext('2d');x.setTransform(r,0,0,r,0,0);x.clearRect(0,0,w,h);return[x,w,h]}
function profile(c,w){const[x,W0,H]=fit(c),T=len(w);let t=0;for(const[s,a,b]of w.s){const x0=t/T*W0,x1=(t+s)/T*W0-1.5,y=v=>H-Math.max(6,v/170*H);const r=Math.min(3,(x1-x0)/2),e=Math.max(x1,x0+1.5);x.fillStyle=x.strokeStyle=zc((a+b)/2,100);x.lineJoin='round';x.lineWidth=Math.max(0,r);x.beginPath();x.moveTo(x0+r/2,H+4);x.lineTo(x0+r/2,y(a)+r/2);x.lineTo(e-r/2,y(b)+r/2);x.lineTo(e-r/2,H+4);x.closePath();x.fill();if(r>0)x.stroke();t+=s}}
function ridge(c,w,steps,f,full){
  const[x,W0,H]=fit(c),P=steps.reduce((a,s)=>a+s.d,0),T=Math.max(P,full?w.length:w.length*1.08,full?1:600);let top=Math.max(150,f*1.35);
  for(const v of w)if(v*1.12>top)top=v*1.12;for(const s of steps)top=Math.max(top,Math.max(s.a,s.b)*f/100*1.12);
  const X=t=>t/T*W0,Y=v=>H-v/top*(H-8);let t=0;
  for(const s of steps){x.beginPath();x.moveTo(X(t),H);x.lineTo(X(t),Y(s.a*f/100));x.lineTo(X(t+s.d),Y(s.b*f/100));x.lineTo(X(t+s.d),H);x.fillStyle=zc((s.a+s.b)/2*f/100,f);x.globalAlpha=.2;x.fill();t+=s.d}
  const n=w.length,bw=Math.max(1,n/Math.max(1,X(n))),crest=[];x.globalAlpha=1;
  for(let i=0;i<n;i+=bw){const a=Math.floor(i),b=Math.min(n,Math.max(a+1,Math.floor(i+bw)));let s=0;for(let k=Math.max(0,a-2);k<b;k++)s+=w[k];s/=b-Math.max(0,a-2);x.fillStyle=f?zc(s,f):'#e0b27c';x.fillRect(X(a),Y(s),Math.max(X(b)-X(a)+.6,1),H);crest.push([X(a),Y(s)],[X(b),Y(s)])}
  if(n>1){x.beginPath();crest.forEach(([a,b],i)=>i?x.lineTo(a,b):x.moveTo(a,b));x.strokeStyle='rgba(23,26,25,.55)';x.lineWidth=2;x.lineJoin='round';x.stroke()}
  if(!full&&n){const y=crest.length?crest[crest.length-1][1]:H,a=Math.min(W0-7,Math.max(7,X(n)));x.fillStyle='rgba(23,26,25,.25)';x.fillRect(a-1,y,2,H);x.fillStyle='#171a19';x.beginPath();x.arc(a,Math.max(7,y),6,0,7);x.fill();x.fillStyle='#ffb000';x.beginPath();x.arc(a,Math.max(7,y),3,0,7);x.fill()}}

/* ---- screens ---- */
/* a screen that opens moves in once (.enter in style.css). Drawing the same screen again does not */
let entering=0;
function enter(n){clearTimeout(entering);document.querySelectorAll('.screen.enter').forEach(e=>e.classList.remove('enter'));const e=document.getElementById(n);if(!e)return;void e.offsetWidth;e.classList.add('enter');entering=setTimeout(()=>e.classList.remove('enter'),1400)}
function show(n){if(n==='home'&&S.ride)n='ride';if(n!==shown){shown=n;enter(n)}screen=n;if(window.PelotonOS)PelotonOS.left(n);document.querySelectorAll('.screen').forEach(e=>e.classList.toggle('on',e.id===n));sheet();endParty();if(n==='home')home();else window.PelotonOS&&PelotonOS.chrome()}
/* a pop-up that closes sinks away. It is out of reach from the first moment */
function leave(v){if(calm())return;const g=document.createElement('div');g.className='veil gone'+(v.classList.contains('up')?' up':'');g.inert=true;g.append(...v.childNodes);g.querySelectorAll('[id]').forEach(e=>e.removeAttribute('id'));document.body.append(g);setTimeout(()=>g.remove(),200)}
function sheet(h,wide,keep){window.PelotonOS&&PelotonOS.sheetChanged();if(!keep){clearInterval(photoWait);B.photoStop()}if(cheerOpen){B.setPref('cheer_'+cheerOpen,'');cheerOpen=''}const v=$('#veil'),was=v.classList.contains('on');if(was&&!h)leave(v);v.classList.toggle('fresh',!was);v.classList.toggle('on',!!h);v.classList.remove('up');v.innerHTML=h?`<div class="sheet${wide?' wide':''}"><div class="sheet-scroll">${h}</div></div>`:'';}
window.goHome=()=>show('home');
window.goBack=()=>{if($('#party'))endParty();else if((screen==='music'||screen==='video')&&!$('#veil').classList.contains('on')){if(!PelotonOS.mediaBack())show('home')}else if($('#veil').classList.contains('on')){if(USERS.length)sheet()}else if(screen==='hist'||screen==='sum'||screen==='prog'||screen==='mod'||screen==='streak')show('home')};

const NAMES={'org.schabi.newpipe':'YouTube','com.metrolist.music':'Metrolist','com.spop.poverlay':'Grupetto','com.peloton.activity':'Peloton','com.apple.atve.androidtv.appletv':'Apple TV','com.apple.atve.amazon.appletv':'Apple TV','com.amazon.amazonvideo.livingroom':'Prime Video','com.amazon.avod.thirdpartyclient':'Prime Video','com.google.android.apps.youtube.unplugged':'YouTube TV','com.amazon.kindle':'Kindle'},
FIRST=['org.schabi.newpipe','com.apple.atve.androidtv.appletv','com.apple.atve.amazon.appletv','com.amazon.amazonvideo.livingroom','com.amazon.avod.thirdpartyclient','com.google.android.apps.youtube.unplugged','com.netflix.mediaclient','com.nuvio.app','com.amazon.kindle','eu.virtualtraining.app','com.virtualtraining.rouvy','com.zwift.zwiftgame','com.spotify.music','org.mozilla.firefox'];
const HIDE=/^com\.(onepeloton|qualcomm)\.|^com\.android\.(webview|soundrecorder)$/;
const media=()=>apps.filter(a=>!/^(com\.android\.|com\.peloton|com\.spop|org\.codeaurora)/.test(a.pkg));
const appBtn=a=>`<button class="app press" ${a.pkg==='org.schabi.newpipe'?'data-os="video"':`data-app="${esc(a.pkg)}"`}><img src="${a.icon}" alt=""><div>${esc(a.name)}</div></button>`;

const home=()=>window.PelotonOS&&PelotonOS.home();

function askFtp(then){let v=ftp||150;const draw=()=>{$('#fv').textContent=v+' W'};
  sheet(`<h2>Your FTP</h2><p>The most power you can hold for about an hour. It sets the targets and colors. Not sure? Start at 150 and take the FTP test later.</p><div class="step"><button class="round press" data-d="-5" aria-label="Lower">−</button><b id="fv"></b><button class="round press" data-d="5" aria-label="Higher">+</button></div><div class="row"><button class="btn" data-do="close">Cancel</button><button class="btn main" id="fs">Save</button></div>`);
  draw();document.querySelectorAll('[data-d]').forEach(b=>b.onclick=()=>{v=Math.max(50,Math.min(500,v+ +b.dataset.d));draw()});$('#fs').onclick=()=>{ftp=v;B.setPref('ftp_'+user,''+v);pushDefaults();sheet();then&&then()}}
function askHrMax(){let v=hrMax||190;const draw=()=>{$('#hv').textContent=v+' bpm'};
  sheet(`<h2>Max heart rate</h2><p>Your highest heart rate — it sets the heart-rate zones and their colors. A rough guess is 220 minus your age; nudge it to your real peak once you've seen it on a hard ride.</p><div class="step"><button class="round press" data-d="-1" aria-label="Lower">\u2212</button><b id="hv"></b><button class="round press" data-d="1" aria-label="Higher">+</button></div><div class="row"><button class="btn" data-do="close">Cancel</button><button class="btn main" id="hs">Save</button></div>`);
  draw();document.querySelectorAll('[data-d]').forEach(b=>b.onclick=()=>{v=Math.max(120,Math.min(220,v+ +b.dataset.d));draw()});$('#hs').onclick=()=>{hrMax=v;B.setPref('hrmax_'+user,''+v);sheet()}}
function riders(){
  const pick=USERS.map(u=>`<button class="who press${u.id===user?' on':''}" data-user="${u.id}"><img class="av" src="${u.photo}" alt=""><span>${esc(u.name)}</span></button>`).join('')+(USERS.length<MAXR?`<button class="who add press" data-do="addRider"><div class="face plus">+</div><span>Add</span></button>`:'');
  sheet(`<h2>Who is riding?</h2><div class="who-row">${pick}</div><div class="row"><button class="btn" data-do="photo">Photo</button><button class="btn" data-do="rename">Name</button><button class="btn" data-do="removeRider">Remove</button></div><div class="row"><button class="btn" data-do="crown">Weekly crown: ${B.pref('crown')==='on'?'on':'off'}</button><button class="btn main" data-do="close">Done</button></div>`)}
function you(){let lb=Math.round(kg*2.2046);const lit=B.brightness();
  const litRow=`<div class="sexrow"><span>Screen brightness</span>${lit<0?'<button class="btn allow" data-do="brightnessAccess">Allow</button>':`<input id="lit" type="range" min="20" max="100" value="${lit}" aria-label="Screen brightness">`}</div>`;
  const fitBlk=`<div class="fit-row">${FIT.map(([k,label,scale])=>{const v=fitv(k,scale);return `<div class="fit"><span>${label}</span><div class="fitstep"><button class="round sm press" data-fit="${k}" data-fd="-1" aria-label="Lower ${label}">\u2212</button><b id="fit_${k}">${v==null?'\u2014':v}</b><button class="round sm press" data-fit="${k}" data-fd="1" aria-label="Raise ${label}">+</button></div></div>`}).join('')}</div>`;
  // One pane per tab, all stacked in one place so the sheet keeps its height
  const panes=[['health','Health',`<div class="step"><button class="round press" data-d="-1" aria-label="Lower">\u2212</button><b id="kv">${lb} lb</b><button class="round press" data-d="1" aria-label="Higher">+</button></div><div class="sexrow"><span>Calorie formula</span><div class="seg" role="group" aria-label="Calorie formula">${[['m','Male'],['f','Female']].map(([k,t])=>`<button data-sex="${k}" aria-pressed="${B.pref('sex_'+user)===k}">${t}</button>`).join('')}</div></div><div class="row"><button class="btn" data-do="hrmax">Max HR: ${hrMax} bpm</button><button class="btn" data-do="hrdev">Heart rate device</button></div>`],
    ['fitness','Fitness',`<h2 class="sub">Bike fit</h2><p style="margin:2px 0 0">Set the bike's dials to these when you get on.</p>${fitBlk}<div class="row"><button class="btn" data-do="ftp">FTP: ${ftp?ftp+' W':'not set'}</button></div>`],
    ['device','Device',`${litRow}<div class="row"><button class="btn" data-do="trainer">Wi-Fi trainer: ${S.trainerOn?'on':'off'}</button><button class="btn" data-do="settings">Tablet settings</button></div><p style="margin:18px 0 0;font-size:16px">${window.PelotonOS?PelotonOS.backupLine():''}</p>`]];
  sheet(`<h2>${esc(U().name)}'s settings</h2><div class="seg tabbar" role="tablist">${panes.map(([k,t],i)=>`<button role="tab" data-pane="${k}" aria-selected="${!i}">${t}</button>`).join('')}</div><div class="panes">${panes.map(([k,,h],i)=>`<div id="pane_${k}"${i?'':' class="on"'}>${h}</div>`).join('')}</div><div class="row"><button class="btn main" data-do="close">Done</button></div>`);
  document.querySelectorAll('[data-pane]').forEach(t=>t.onclick=()=>{document.querySelectorAll('[data-pane]').forEach(x=>x.setAttribute('aria-selected',x===t));document.querySelectorAll('.panes>div').forEach(p=>p.classList.toggle('on',p.id==='pane_'+t.dataset.pane))});
  document.querySelectorAll('[data-d]').forEach(b=>b.onclick=()=>{lb=Math.max(70,Math.min(400,lb+ +b.dataset.d));kg=lb/2.2046;B.setPref('kg_'+user,''+kg);pushDefaults();$('#kv').textContent=lb+' lb'});
  if(lit>=0)$('#lit').oninput=e=>B.setBrightness(+e.target.value);
  document.querySelectorAll('[data-fit]').forEach(b=>b.onclick=()=>{const k=b.dataset.fit,F=FIT.find(f=>f[0]===k),scale=F[2],cur=fitv(k,scale);let v;if(cur==null)v=F[3];else{let i=Math.max(0,Math.min(scale.length-1,scale.indexOf(cur)+(+b.dataset.fd)));v=scale[i]}B.setPref(k+'_'+user,v);document.getElementById('fit_'+k).textContent=v})}

/* ---- riders: add, rename, photo from a phone, remove ---- */
function nameSheet(u){const first=!USERS.length;
  sheet(`<h2>${u?'Change name':first?'Who rides this bike?':'Add a rider'}</h2><p>${first?'Start with your own name. You can add everyone else after.':'Each rider keeps their own rides, goals and settings.'}</p><input id="nm" class="field" maxlength="14" autocomplete="off" autocapitalize="words" aria-label="Rider name" value="${u?esc(u.name):''}"><div class="row">${first?'':'<button class="btn" data-do="riders">Cancel</button>'}<button class="btn main" id="nmS">Save</button></div>`);
  $('#veil').classList.add('up');const f=$('#nm');f.focus();
  const go=()=>{const n=f.value.trim();if(!n){f.focus();return}f.blur();
    if(u){u.name=n;saveRiders();loadPhoto(u);home();return riders()}
    const r={id:'r'+Date.now(),name:n,file:''};USERS.push(r);saveRiders();loadPhoto(r);switchUser(r.id);photoSheet(true)};
  $('#nmS').onclick=go;f.onkeydown=e=>{if(e.key==='Enter')go()}}
function photoSheet(fresh){const u=U(),had=B.photo(u.id);sheet();const url=B.photoStart(u.id);
  sheet(`<h2>${esc(u.name)}'s photo</h2>`+(url?`<div class="snap"><canvas id="qr" aria-label="Code to scan with a phone"></canvas><div><p>Point your phone's camera at this code and pick a picture.</p><p>Or type this address on your phone:<br><b>${url.replace('http://','')}</b></p><p>The phone has to be on the same Wi-Fi as the bike.</p></div></div>`:'<p>The bike is not on Wi-Fi. Connect it in Tablet settings, then try again.</p>')
   +`<div class="row">${!fresh&&(had||u.file)?'<button class="btn" data-do="photoClear">Remove photo</button>':''}<button class="btn main" data-do="photoDone">${fresh===true?'Skip for now':'Done'}</button></div>`,false,true);
  if(!url)return;drawQr($('#qr'),url);
  photoWait=setInterval(()=>{const p=B.photo(u.id);if(p&&p!==had){loadPhoto(u);home();sheet(`<div class="cheerpop"><img class="av" src="${u.photo}" alt=""><h2>Looking good, ${esc(u.name)}</h2></div><div class="row"><button class="btn main" data-do="riders">Done</button></div>`)}},700)}
function removeSheet(){const n=uRides(user).length;if(USERS.length<2)return sheet('<h2>This is the only rider</h2><p>Add someone else first, then you can remove this one.</p><div class="row"><button class="btn main" data-do="riders">Back</button></div>');
  sheet(`<h2>Remove ${esc(U().name)}?</h2><p>${n?`This also deletes ${n} saved ride${n>1?'s':''}. `:''}This cannot be undone.</p><div class="row"><button class="btn" data-do="riders">Keep</button><button class="btn main" data-do="removeYes">Remove</button></div>`)}
function removeRider(){if(USERS.length<2||S.ride)return sheet();uRides(user).forEach(x=>{B.remove(''+x.id);B.setPref('race_'+x.id,'')});B.photoRemove(user);USERS=USERS.filter(u=>u.id!==user);saveRiders();USERS.forEach(loadPhoto);switchUser(USERS[0].id);riders()}
/* ROUVY runs on a computer and streams here through Moonlight */
function openRouvy(){const c=SETUP.computer||{};if(!B.stream(c.name||'',c.uuid||''))sheet('<h2>Moonlight is not installed yet</h2><p>ROUVY runs on your computer and shows up here through the free Moonlight app. Ask your AI to do the ROUVY step.</p><div class="row"><button class="btn main" data-do="close">Close</button></div>')}

/* QR code: byte mode, version 3, level L (up to 53 characters), mask 0 */
function qrBits(text){
  const N=29,D=55,E=15,EX=[],LG=[];for(let i=0,x=1;i<255;i++){EX[i]=x;LG[x]=i;x<<=1;if(x&256)x^=285}
  const mul=(a,b)=>a&&b?EX[(LG[a]+LG[b])%255]:0,by=[...text].map(c=>c.charCodeAt(0)),bits=[];if(by.length>53)return null;
  const put=(v,n)=>{for(let i=n-1;i>=0;i--)bits.push(v>>i&1)};put(4,4);put(by.length,8);by.forEach(b=>put(b,8));put(0,4);while(bits.length%8)bits.push(0);
  const d=[];for(let i=0;i<bits.length;i+=8)d.push(parseInt(bits.slice(i,i+8).join(''),2));for(let k=0;d.length<D;k++)d.push(k%2?17:236);
  let g=[1];for(let i=0;i<E;i++){const n=Array(g.length+1).fill(0);g.forEach((c,j)=>{n[j]^=c;n[j+1]^=mul(c,EX[i])});g=n}
  const r=[...d,...Array(E).fill(0)];for(let i=0;i<D;i++){const f=r[i];if(f)g.forEach((c,j)=>r[i+j]^=mul(c,f))}
  const all=[...d,...r.slice(D)].flatMap(b=>[7,6,5,4,3,2,1,0].map(k=>b>>k&1)),m=Array.from({length:N},()=>Array(N).fill(null));
  const box=(y,x,s,f)=>{for(let i=0;i<s;i++)for(let j=0;j<s;j++)if(m[y+i]&&x+j>=0&&x+j<N)m[y+i][x+j]=f(i,j)};
  [[0,0],[0,N-7],[N-7,0]].forEach(([y,x])=>{box(y-1,x-1,9,()=>0);box(y,x,7,(i,j)=>+(i%6===0||j%6===0||(i>1&&i<5&&j>1&&j<5)))});
  box(20,20,5,(i,j)=>+(i%4===0||j%4===0||(i===2&&j===2)));for(let i=8;i<N-8;i++){m[6][i]=m[i][6]=+(i%2===0)}
  const F=[1,1,1,0,1,1,1,1,1,0,0,0,1,0,0];   /* format: level L, mask 0 */
  for(let i=0;i<15;i++){const v=F[i];if(i<6)m[8][i]=v;else if(i<8)m[8][i+1]=v;else if(i===8)m[7][8]=v;else m[14-i][8]=v;if(i<7)m[N-1-i][8]=v;else m[8][N-15+i]=v}m[N-8][8]=1;
  let k=0,up=true;for(let c=N-1;c>0;c-=2){if(c===6)c--;for(let i=0;i<N;i++){const y=up?N-1-i:i;for(const x of[c,c-1])if(m[y][x]===null)m[y][x]=(all[k++]||0)^((y+x)%2===0?1:0)}up=!up}
  return m}
function drawQr(c,text){const m=qrBits(text);if(!m){c.remove();return}const q=4,s=8,n=(m.length+q*2)*s;c.width=c.height=n;const x=c.getContext('2d');x.fillStyle='#fff';x.fillRect(0,0,n,n);x.fillStyle='#1c0f0c';m.forEach((r,i)=>r.forEach((v,j)=>v&&x.fillRect((j+q)*s,(i+q)*s,s,s)))}

function start(w,rid){if(w&&!ftp)return askFtp(()=>start(w));
  const o={name:w?w.name:rid?'Race':'Free ride',ftp,kg,user};if(w)o.steps=w.s.map(([d,a,b,rpm,cue])=>({d,a,b,rpm,cue}));
  startWith(o,rid)}
function startWith(o,rid){
  if(!B.begin(JSON.stringify(o)))return sheet('<h2>Could not start</h2><p>The ride service is not running. Close this and try again.</p><div class="row"><button class="btn main" data-do="close">Close</button></div>');
  if(rid){const s=J(B.state());if(s&&s.ride)B.setPref('race_'+s.ride.id,''+rid)}
  trace=[];plan=o.steps||[];lastT=lastStep=-1;raceFor=0;show('ride');poll()}

function summary(o,fresh){
  const w=W.find(x=>x.name===o.name&&x.test);let test='';
  if(fresh&&w&&o.w.length>=w.test[0]+w.test[1]){const p=o.w.slice(w.test[0],w.test[0]+w.test[1]),v=Math.round(p.reduce((a,b)=>a+b,0)/p.length*.95);test=`<button class="btn main" data-ftp="${v}">Set my FTP to ${v} W</button>`}
  const su=byId(o.user);
  const chips=[],best=fresh?prNow(o).map(b=>b.toLowerCase().replace('best ','')):[],g=B.pref('race_'+o.id)&&ghost(B.pref('race_'+o.id));
  if(g){const v=raceEnd(o,g),n=ghostName(g,o.user);chips.push(v==null?`${((g.m-o.m)/1609.34).toFixed(1)} miles short of ${n}`:Math.abs(v)<.5?`Tied ${n}`:v>0?`Beat ${n} by ${secs(v)}`:`${secs(v)} behind ${n}`)}
  if(window.PelotonOS)chips.push(...PelotonOS.result(o));
  if(fresh&&leader()===su.id&&leader(o.id)!==su.id)chips.push('Took the crown');
  if(fresh){const n=streakOf(su.id);if(n>1)chips.push(`${n} day streak`)}
  if(best.length>2)chips.push(`${best.length} new bests: ${best.join(', ')}`);else best.forEach(b=>chips.push('New best: '+b));
  const hrCells=o.maxHr>0?`<div><b><i class="dot" style="background:${hzc(Math.round(o.avgHr),hrMax)}"></i>${Math.round(o.avgHr)}</b><span>avg bpm</span></div><div><b><i class="dot" style="background:${hzc(o.maxHr,hrMax)}"></i>${o.maxHr}</b><span>peak bpm</span></div>`:'';
  $('#sum').innerHTML=`<div class="sumtop"><img class="av" src="${su.photo}" alt=""><div><h1>${esc(o.name)}</h1><p>${esc(su.name)} \u00b7 ${new Date(o.id).toLocaleString([], {weekday:'long',month:'long',day:'numeric',hour:'numeric',minute:'2-digit'})}</p></div></div>${chips.length?`<div class="prs">${chips.map((p,i)=>`<span class="pr" style="--i:${i}">${p}</span>`).join('')}</div>`:''}<div class="big4"><div><b>${mmss(o.t)}</b><span>time</span></div><div><b>${cal(o.kcal)}</b><span>calories</span></div><div><b>${Math.round(o.kj)}</b><span>kJ</span></div><div><b>${Math.round(o.avgW)}</b><span>avg watts</span></div><div><b>${o.maxW}</b><span>peak watts</span></div>${hrCells}<div><b>${Math.round(o.avgC)}</b><span>avg cadence</span></div><div><b>${(o.m/1609.34).toFixed(1)}</b><span>miles</span></div></div>${window.PelotonOS?PelotonOS.powerCard(o):''}<canvas></canvas><p class="calnote">${cal(o.kcal-o.restKcal)} calories came from the ride and ${cal(o.restKcal)} is what your body uses at rest. Worked out from your watts, weight and time.</p><div class="row">${test}<button class="btn main" data-do="home">Done</button>${!fresh&&o.t>=180&&o.m>0?`<button class="btn" data-race="${o.id}">Race this ride</button>`:''}<button class="btn" data-del="${o.id}">Delete ride</button></div>`;
  show('sum');ridge($('#sum canvas'),o.w,o.steps||[],o.ftp,true);if(fresh&&goalHit(o))party(su.id)}
function hist(){const r=(J(B.rides())||[]).filter(x=>x.user===user);$('#hist').innerHTML=`<div class="top"><h1>${esc(U().name)}'s rides</h1><button class="btn" style="flex:none;padding:0 24px;margin:0 12px 0 auto" data-do="week">Progress and records</button><button class="btn" style="flex:none;padding:0 24px" data-os="streak">Streak</button></div>`+(r.length?r.map((o,i)=>`<button class="ride press" style="--i:${Math.min(i,8)}" data-ride="${o.id}"><div><b>${esc(o.name)}</b><span>${new Date(o.id).toLocaleDateString([], {weekday:'short',month:'short',day:'numeric'})}</span></div><div>${mmss(o.t)}<span>time</span></div><div>${cal(o.kcal)}<span>calories</span></div><div>${Math.round(o.kj)}<span>kJ</span></div><div>${Math.round(o.avgW)}<span>avg watts</span></div></button>`).join(''):'<div class="empty"><img src="empty.svg" alt=""><h2>The road is all yours</h2><p>Ride for at least a minute and it shows up here.</p></div>');show('hist')}

function prog(){const w=week(user),g=goalOf(user),st=streakOf(user);
  const lead=leader(),vs=USERS.map(u=>({u,w:week(u.id)})),mx=Math.max(1,...vs.map(v=>v.w.min));
  const r=uRides(user),recRows=r.length?REC.map(([k,label,fmt])=>{const b=bestRide(r,k);return `<div class="rec"><span>${label}</span><b>${fmt(+b[k]||0)}</b><em>${new Date(b.id).toLocaleDateString([], {month:'short',day:'numeric'})}</em></div>`}).join(''):'<p style="color:var(--soft);font-size:19px">Finish a ride and your records show up here.</p>';
  $('#prog').innerHTML=`<div class="top"><h1>${esc(U().name)}'s progress</h1><button class="btn" style="flex:none;padding:0 24px" data-do="hist">All rides</button></div><div class="pwrap">`+calCard()
   +`<div class="pcard"><h2>Last 7 days</h2><div class="vslist">${vs.map(v=>`<button class="vsrow press" data-face="${v.u.id}">${face(v.u,v.w,lead)}<div class="vsb"><div class="vshead"><b>${esc(v.u.name)}</b><span>${v.w.n} ride${v.w.n===1?'':'s'}, ${v.w.min} min, ${cal(v.w.kcal)} cal</span></div><div class="bar"><i style="width:${(v.w.min/mx*100)|0}%"></i></div></div></button>`).join('')}</div></div>`
   +`<div class="pcard"><div class="pgoal"><div class="pgt"><h2>Weekly goal</h2><p>${w.n} of ${g} done</p></div><div class="gset"><button class="round sm press" data-goal="-1" aria-label="Lower goal">\u2212</button><b>${g}</b><button class="round sm press" data-goal="1" aria-label="Raise goal">+</button></div></div><p class="note">${st?`${st} day streak`:'No streak right now'}</p></div>`
   +`<div class="pcard full"><h2>Records</h2><div class="recs">${recRows}</div></div></div>`;
  show('prog')}

/* ---- live data ---- */
let ac;function beep(f){try{ac=ac||new AudioContext();const o=ac.createOscillator(),g=ac.createGain();o.frequency.value=f;g.gain.setValueAtTime(.18,ac.currentTime);g.gain.exponentialRampToValueAtTime(.001,ac.currentTime+.25);o.connect(g).connect(ac.destination);o.start();o.stop(ac.currentTime+.26)}catch(e){}}
let resumed=false;
function poll(){
  const had=!!S.ride;S=J(B.state())||{live:false};const r=S.ride;
  if(window.PelotonOS){if(had!==!!r)PelotonOS.chrome();PelotonOS.data(S)}
  if(r&&!resumed&&screen==='home'){const f=J(B.trace());if(f){trace=f.w;plan=f.steps;show('ride')}}
  resumed=!!r;if(!r||screen!=='ride')return;
  if(r.t>trace.length+1){const f=J(B.trace());if(f){trace=f.w;plan=f.steps}}
  window.PelotonOS&&PelotonOS.draw(S,raceTick(r));
  if(r.t!==lastT){const st=r.step;while(trace.length<r.t)trace.push(r.last);lastT=r.t;if($('#trace').clientWidth)ridge($('#trace'),trace,plan,r.ftp);if(st&&!r.paused){if(st.left<=3)beep(660);if(st.i!==lastStep&&lastStep>=0)beep(990);lastStep=st.i}}}

document.addEventListener('click',e=>{
  const t=e.target.closest('[data-do],[data-w],[data-app],[data-ride],[data-del],[data-ftp],[data-user],[data-goal],[data-cal],[data-bar],[data-sex],[data-face],[data-race],[data-rideas],[data-cheer]');if(!t){if(e.target.id==='veil'&&USERS.length)sheet();return}const d=t.dataset;
  if(d.user){const same=d.user===user;switchUser(d.user);return same?sheet():showCheers()||sheet()}
  if(d.face)return profileSheet(d.face);
  if(d.rideas){switchUser(d.rideas);return showCheers()||start()}
  if(d.cheer)return sendCheer(d.cheer);
  if(d.race)return start(null,d.race);
  if(d.cal){calTab=d.cal;calPick=-1;return calDraw()}
  if(d.bar){calPick=+d.bar;return calDraw()}
  if(d.sex){B.setPref('sex_'+user,d.sex);document.querySelectorAll('[data-sex]').forEach(b=>b.setAttribute('aria-pressed',b.dataset.sex===d.sex));if(screen==='home')home();else if(screen==='prog')calDraw();return}
  if(d.w)return start(W[+d.w]);
  if(d.app){if(!B.open(d.app))sheet('<h2>That app did not open</h2><p>It may have been removed.</p><div class="row"><button class="btn main" data-do="close">Close</button></div>');else sheet();return}
  if(d.ride){const o=J(B.ride(d.ride));return o&&summary(o)}
  if(d.del)return sheet(`<h2>Delete this ride?</h2><p>This cannot be undone.</p><div class="row"><button class="btn" data-do="close">Keep it</button><button class="btn main" data-do="del" data-id="${d.del}">Delete</button></div>`);
  if(d.ftp){ftp=+d.ftp;B.setPref('ftp_'+user,d.ftp);pushDefaults();t.textContent='FTP saved';return}
  if(d.goal){const g=Math.max(1,Math.min(14,goalOf(user)+ +d.goal));B.setPref('goal_'+user,''+g);return prog()}
  ({trainer:()=>{B.trainer(!S.trainerOn);poll();t.textContent='Wi-Fi trainer: '+(S.trainerOn?'on':'off')},free:()=>start(),link:()=>sheet(`<h2>${S.live?'Bike connected':'Looking for the bike'}</h2><p>${S.live?'Pedals and resistance are coming through.':esc(S.error||'No answer from the bike yet.')}</p><div class="row"><button class="btn" data-do="settings">Tablet settings</button><button class="btn main" data-do="close">Close</button></div>`),hr:()=>PelotonOS.heart(),hrdev:()=>PelotonOS.heart(),crown:()=>{B.setPref('crown',B.pref('crown')==='on'?'':'on');home();riders()},rouvy:openRouvy,addRider:()=>nameSheet(),rename:()=>nameSheet(U()),photo:photoSheet,photoDone:riders,riders,photoClear:()=>{B.photoRemove(user);U().file='';saveRiders();loadPhoto(U());home();riders()},removeRider:removeSheet,removeYes:removeRider,close:()=>sheet(),home:()=>show('home'),hist,you,week:()=>{calPick=-1;prog()},ftp:()=>askFtp(),hrmax:()=>askHrMax(),settings:()=>B.settings(),brightnessAccess:()=>{B.brightnessAccess();sheet()},race:raceSheet,cheer:cheerSheet,party:endParty,del:()=>{B.remove(d.id);B.setPref('race_'+d.id,'');hist()},
    more:()=>sheet(`<h2>All apps</h2><p>Your numbers float on top of whatever you open.</p><div class="grid">${PelotonOS.tiles()}${apps.some(a=>a.pkg==='com.limelight')?'<button class="app press" data-do="rouvy"><img src="rouvy.png" alt=""><div>ROUVY</div></button>':''}${apps.map(appBtn).join('')}</div>`),
    watch:()=>sheet(`<h2>Watch something</h2><p>The ride keeps recording. Your numbers float on top. Tap the house on the bar to come back.</p><div class="grid">${media().map(appBtn).join('')}</div>`),
    pause:()=>{B.toggle();poll()},
    end:()=>sheet('<h2>End this ride?</h2><p>Rides shorter than a minute are not saved.</p><div class="row"><button class="btn" data-do="close">Keep riding</button><button class="btn main" data-do="finish">End ride</button></div>'),
    finish:()=>{const id=B.end();S={};resumed=false;const o=id!=='0'&&J(B.ride(id));o?summary(o,true):show('home')}})[d.do]?.()});

function clock(){const n=new Date();$('#clock').textContent=n.toLocaleTimeString([], {hour:'numeric',minute:'2-digit'}).replace(/\s?[AP]M/i,'');$('#date').textContent=n.toLocaleDateString([], {weekday:'short'})+' '+n.getDate()}
function loadApps(show){apps=(J(B.apps())||[]).filter(a=>!HIDE.test(a.pkg)).map(a=>({...a,name:NAMES[a.pkg]||a.name}));apps.sort((a,b)=>{const p=x=>{const i=FIRST.indexOf(x.pkg);return i<0?99:i};return p(a)-p(b)||a.name.localeCompare(b.name)});if(show&&screen==='home')home()}
loadApps();
pushDefaults();clock();setInterval(clock,5000);show('home');setInterval(poll,200);poll();if(!USERS.length)nameSheet();else if(screen==='home')showCheers();
setTimeout(()=>console.log('viewport '+innerWidth+'x'+innerHeight+' dpr '+devicePixelRatio),500);
