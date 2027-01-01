'use strict';
/* Example module: live power with a 30-second average and watts per kg. */
(()=>{
  let el,api,seen=[];
  PelotonOS.register({
    id:'gauges',name:'Gauges',icon:'<path d="M4 17a8 8 0 1 1 16 0M12 17l4-6"/>',
    open(root,a){el=root;api=a;seen=[];
      el.innerHTML='<div class="big4">'+[['w','watts'],['avg','30 sec average'],['wkg','watts per kg'],['c','cadence'],['r','resistance']].map(([k,t])=>`<div><b data-v="${k}">–</b><span>${t}</span></div>`).join('')+'</div>'},
    data(s){const now=Date.now(),set=(k,v)=>el.querySelector(`[data-v="${k}"]`).textContent=s.live?v:'–';
      if(s.live)seen.push([now,s.w]);seen=seen.filter(x=>now-x[0]<30000);
      const avg=seen.reduce((t,x)=>t+x[1],0)/(seen.length||1);
      set('w',s.w);set('avg',Math.round(avg));set('wkg',(avg/api.rider().kg).toFixed(1));set('c',s.c);set('r',s.r)},
    close(){el=null;seen=[]},
  });
})();
