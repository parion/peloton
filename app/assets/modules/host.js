'use strict';
/* Loads every folder in modules/ and gives it a tile in the dock and a full screen.
   A module is modules/<id>/module.js calling PelotonOS.register({...}). See docs/MODULES.md. */
window.PelotonOS=(()=>{
  const mods=new Map();let open=null;
  const safe=(m,f,...a)=>{try{return m[f]&&m[f](...a)}catch(e){console.error('module '+m.id+' '+f+': '+(e&&e.stack||e))}};
  const api=m=>({state:()=>S,rider:()=>({id:user,name:U().name,ftp,kg,hrMax}),rides:()=>uRides(user),home:()=>show('home'),startRide:()=>start(),
    pref:k=>B.pref('mod_'+m.id+'_'+k),setPref:(k,v)=>B.setPref('mod_'+m.id+'_'+k,String(v))});
  const close=()=>{if(!open)return;const m=open;open=null;safe(m,'close');$('#modBody').innerHTML=''};
  return{
    register(m){if(!/^[a-z0-9-]+$/.test(m.id||'')||!m.name||typeof m.open!=='function'){console.error('module rejected: needs id, name and open()');return}mods.set(m.id,m);if(screen==='home')home()},
    tiles:()=>[...mods.values()].map(m=>`<button class="app press" data-mod="${m.id}"><span class="sys"><svg class="i" viewBox="0 0 24 24">${m.icon||'<circle cx="12" cy="12" r="8"/>'}</svg></span><div>${esc(m.name)}</div></button>`).join(''),
    launch(id){const m=mods.get(id);if(!m)return;close();show('mod');$('#modTitle').textContent=m.name;open=m;safe(m,'open',$('#modBody'),api(m));safe(m,'data',S)},
    left(n){if(n!=='mod')close()},
    data(s){if(open)safe(open,'data',s)},
  }})();
document.addEventListener('click',e=>{const t=e.target.closest('[data-mod]');if(t)PelotonOS.launch(t.dataset.mod)});
(window.MODULES||[]).forEach(id=>{const s=document.createElement('script');s.src='modules/'+id+'/module.js';s.onerror=()=>console.error('module '+id+' did not load');document.body.append(s)});
