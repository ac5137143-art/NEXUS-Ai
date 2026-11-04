const vm=require('vm'),fs=require('fs');
const A='/home/claude/nexus/app/src/main/assets/';
// ---- мини-DOM ----
class T{constructor(t){this.nodeType=3;this.text=String(t)}}
class E{constructor(tag){this.nodeType=1;this.tag=tag;this.children=[];this.attrs={};this.ls={};this.parent=null;this.className='';this.dataset={};this.hidden=false;this.value='';this.scrollTop=0;this._tc='';
 const self=this;this.classList={toggle:(c,f)=>{const s=new Set(self.className.split(' ').filter(Boolean));(f===undefined?!s.has(c):f)?s.add(c):s.delete(c);self.className=[...s].join(' ')},add:c=>self.classList.toggle(c,true),contains:c=>self.className.split(' ').includes(c)}}
 setAttribute(k,v){this.attrs[k]=v;if(k==='value')this.value=v;if(k==='checked')this.checked=true}
 append(...k){for(const c of k){if(c.parent)c.parent=null;c.parent=this;this.children.push(c)}}
 replaceChildren(...k){this.children=[];this.append(...k)}
 get lastChild(){return this.children[this.children.length-1]}
 replaceWith(n){const p=this.parent;const i=p.children.indexOf(this);p.children[i]=n;n.parent=p}
 addEventListener(t,f){(this.ls[t]=this.ls[t]||[]).push(f)}
 set textContent(v){this.children=[new T(v)]}
 set innerHTML(v){this.html=v}
 get text(){return this.children.map(c=>c.nodeType===3?c.text:c.text).join('')}
}
const reg={};
for(const id of ['hdr','ttl','wchip','view','nav','sheet','toast']){const e=new E('div');e.setAttribute('id',id);reg[id]=e}
reg.sheet.hidden=true;reg.toast.hidden=true;
const doc={createElement:t=>new E(t),createElementNS:(ns,t)=>new E(t),createTextNode:t=>new T(t),getElementById:id=>reg[id],body:new E('body'),hidden:false,addEventListener(){}};
// ---- фейковый мост ----
const world={id:'w1',name:'Эльфийский лес',description:'Тихий мир',kind:'Фэнтези',created_at:1,updated_at:2};
const chars=[{id:'c1',name:'Лера',role:'Маг',age:'20',species:'Человек',updated_at:2,top_goal:'Найти книгу',trait_count:2,archetype_count:1},{id:'c2',name:'Андрей',role:'',age:'',species:'',updated_at:2,top_goal:null,trait_count:0,archetype_count:0}];
const calls=[];
const handlers={
 dashboard:()=>({worldCount:1,world,characterCount:2,eventCount:3,events:[{text:'Мир создан',created_at:1}]}),
 info:()=>({appVersion:'0.3.0',schemaVersion:3}),activeWorld:()=>({id:'w1',name:'Эльфийский лес'}),
 listWorlds:()=>({worlds:[{...world,character_count:2,event_count:3,rule_count:1,location_count:2}],activeId:'w1'}),
 listCharacters:()=>({world:{id:'w1',name:'Эльфийский лес'},characters:chars}),
 getCharacter:a=>({ch:{id:a.id,world_id:'w1',name:'Лера',role:'Маг',age:'20',gender:'',species:'Человек',description:'d',appearance:'a',motivation:'m',habits:'h',schedule:'s',restrictions:'r'},
  traits:[{ref:'soc.1',intensity:70},{ref:'c.zzz',intensity:30}],archetypes:[{ref:'tsundere',intensity:50}],
  goals:[{id:'g1',text:'Найти книгу',priority:1,status:'active'},{id:'g2',text:'Выспаться',priority:3,status:'done'}],
  state:[{kind:'need',key:'sleep',value:40},{kind:'emotion',key:'joy',value:60}],
  relations:[{to_id:'c2',param:'trust',value:80}],incoming:[{from_id:'c2',param:'trust',value:55}],others:[{id:'c2',name:'Андрей'}]}),
 listCustom:()=>({traits:[{id:'c.zzz',name:'Своя черта',category:'',description:''}],archetypes:[{id:'c.aaa',name:'Свой',description:'x'}]}),
 listRules:()=>[{id:'r1',category:'absolute',text:'Нельзя телепортироваться'}],
 getUi:()=>({reduce_motion:'0'}),
 simState:()=>({status:'paused',worldMin:600,day:1,time:'10:00',sky:'day',speed:1,mode:'normal',aiEnabled:true,tick:20,pendingAi:1,lastError:'',ai:{applied:2,stale:1,failed:0},locations:[{id:'l1',name:'Кафе',description:''},{id:'l2',name:'Дом',description:''}],characters:[{id:'c1',name:'Лера',is_player:true,location_id:'l1',location:'Кафе',activity:'Пьёт чай',kind:'leisure',mood:'joy',moodLevel:40,needs:{sleep:12,food:70,social:40},emotions:{joy:40}},{id:'c2',name:'Андрей',location_id:'l1',location:'Кафе',activity:'Встречает друзей',kind:'social',mood:'',moodLevel:0,needs:{},emotions:{}},{id:'c3',name:'Боря',location_id:null,location:'',activity:'',kind:'idle',mood:'anger',moodLevel:30,needs:{},emotions:{anger:30}}]}),
 simControl:()=>handlers.simState(),
 simFeed:()=>({events:[{id:'e1',kind:'conversation',text:'Лера и Андрей поговорили',detail:'Лера: Привет\nАндрей: Привет',created_at:1,world_time:'День 1, 10:00',location:'Кафе',importance:2,tag:'',participants:'Лера, Андрей',witnesses:null}],changes:[{param:'trust',delta:3,reason:'был вежлив',world_min:600,from_name:'Лера',to_name:'Андрей'}]}),
 graphData:()=>({characters:[{id:'c1',name:'Лера'},{id:'c2',name:'Андрей'},{id:'c3',name:'Боря'}],relations:[{from_id:'c1',to_id:'c2',param:'friendship',value:70},{from_id:'c2',to_id:'c1',param:'friendship',value:60},{from_id:'c1',to_id:'c2',param:'romance',value:80},{from_id:'c3',to_id:'c1',param:'irritation',value:90}]}),
 listLocations:()=>[{id:'l1',name:'Кафе',description:''},{id:'l2',name:'Дом',description:''}],
 listSchedule:()=>[{id:'b1',start_min:1380,end_min:420,kind:'sleep',activity:'Спит',location_id:'l2',location:'Дом'}],
 applyDefaultNeeds:()=>null, playerAction:()=>handlers.simState(), setPlayer:()=>null, openUrl:()=>null, addScheduleBlock:()=>({id:'b2'}), cloneConnection:()=>({id:'k2'}), addLocation:()=>({id:'l3'}),

 listConnections:()=>[{id:'k1',name:'Groq',provider:'groq',format:'openai_chat',base_url:'https://api.groq.com/openai/v1',auth_type:'bearer',auth_header:'',extra_headers:'{}',model:'llama',timeout_ms:60000,price_in:0,price_out:0,enabled:1,last_status:'ok',last_error:'',has_key:true,is_default:true,group_id:'k1'},{id:'k3',name:'Groq',provider:'groq',format:'openai_chat',base_url:'https://api.groq.com/openai/v1',auth_type:'bearer',auth_header:'',extra_headers:'{}',model:'mixtral',timeout_ms:60000,price_in:0,price_out:0,enabled:1,last_status:'RATE_LIMIT',last_error:'',has_key:true,is_default:false,group_id:'k1'}],
 getRouting:()=>({default:'k1',tasks:{memory:'k1'}}),
 budgetStatus:()=>({requestsToday:3,tokensToday:1200,costToday:0.0012,stopped:'',inflight:0,limits:{max_requests_day:0,max_tokens_day:0,max_cost_day:0,min_interval_ms:5000,max_parallel:2,max_request_tokens:0}}),
 requestStats:()=>({totals:{n:4,ok:3,errors:1,blocked:0,tokens_in:100,tokens_out:50,cost:0.01,retries:1,estimated:1,avg_ms:420},byModel:[{model:'llama',n:4,tokens:150,cost:0.01}],byTask:[{task:'test',n:4,tokens:150}],errors:[{error_kind:'RATE_LIMIT',n:1}]}),
 requestLog:()=>[{ts:1,model:'llama',task:'test',status:'ok',error_kind:'',http_code:200,ms:300,tokens_in:10,tokens_out:2,est:0,cost:0,retries:0}],
 listEvents:()=>[{id:'e1',kind:'world',text:'Лера выпила чай',created_at:1,world_time:'вт 08:15',location:'Кухня',importance:2,tag:'чай',participants:'Лера',witnesses:null}],
 knowledgeOf:()=>({items:[{id:'k1',content:'Лера выпила чай',source_type:'participated',source_label:'участвовал(а)',confidence:100,status:'confirmed',is_private:0,pinned:0,locked:0,summary_id:null,note:'',acquired_at:1,world_time:'вт',location:'Кухня',importance:2},
   {id:'k2',content:'Говорят, секрет',source_type:'rumor',source_label:'слух',confidence:40,status:'rumor',is_private:0,pinned:1,locked:1,summary_id:'s1',note:'',acquired_at:1}],summaries:[{id:'s1',kind:'period',content:'День: ...',version:2,pinned:0,updated_at:1}]}),
 consistencyCheck:()=>[{severity:'error',kind:'no_source',text:'Знание без источника',ref:'x'}],
 expandSummary:()=>({summary:{id:'s1',content:'День',pinned:0},items:[{content:'a',world_time:'',location:'',acquired_at:1}],versions:[{version:2},{version:1}]}),
 memorySelfTest:()=>[{name:'1. Андрей не знает',ok:true,detail:'ok'},{name:'x',ok:false,detail:'bad'}],
 compressMemory:()=>({periodSummaries:1,compressedItems:3,habits:1}),
 tellKnowledge:()=>({created:true,id:'n'}),
 testConnection:a=>{setTimeout(()=>sandbox.window.onNativeEvent({type:'ai',id:a.reqId,ok:true,text:'ок',ms:5}),10);return {reqId:a.reqId}},
 listModels:a=>{setTimeout(()=>sandbox.window.onNativeEvent({type:'models',id:a.reqId,ok:true,text:'m1\nm2',ms:5}),10);return {reqId:a.reqId}},
 aiRun:a=>{setTimeout(()=>sandbox.window.onNativeEvent({type:'ai',id:a.reqId,ok:true,text:'Вот профиль: ```json\n{"name":"Лера","role":"студентка","traits":[{"name":"Умение слушать","value":70},{"name":"Несуществующая","value":5}],"archetypes":[{"id":"dandere","value":60}],"goals":["Найти книгу"],"assumptions":["Возраст не указан"]}\n```',ms:5}),10);return {reqId:a.reqId}},
};
const sandbox={document:doc,console,setTimeout,clearTimeout,setInterval,clearInterval,Map,Set,Object,Array,JSON,Date,String,Number,Promise,Math,
 NexusNative:{call:(m,a)=>{calls.push(m);const f=handlers[m];try{return JSON.stringify({ok:true,data:f?f(JSON.parse(a)):(m.startsWith('create')||m.startsWith('add')||m==='saveWorld'?{id:'new1'}:null)})}catch(e){return JSON.stringify({ok:false,error:String(e)})}}}};
sandbox.window=sandbox;sandbox.globalThis=sandbox;
const ctx=vm.createContext(sandbox);
vm.runInContext(fs.readFileSync(A+'catalog.js','utf8'),ctx);
vm.runInContext(fs.readFileSync(A+'app.js','utf8'),ctx);
const run=c=>vm.runInContext(c,ctx);
const walk=(n,f)=>{f(n);(n.children||[]).forEach(c=>walk(c,f))};
let fails=0;
const check=(label)=>{let err=null;walk(reg.view,n=>{if(n.nodeType===1&&n.className.includes('err'))err=n.text});walk(reg.sheet,n=>{if(n.nodeType===1&&n.className.includes('err'))err=n.text});
 if(err){fails++;console.log('FAIL',label,err)}else console.log('ok  ',label)};
const click=(root,text)=>{let hit=null;walk(root,n=>{if(!hit&&n.nodeType===1&&n.ls.click&&n.text.includes(text))hit=n});if(!hit)throw new Error('нет кнопки: '+text);hit.ls.click.forEach(f=>f({}));};
try{
 check('home');
 for(const v of ['worlds','chars','catalog','more','settings']){run(`go('${v}')`);check(v)}
 run("cs.seg='arch'");run("go('catalog')");check('catalog/arch');
 for(const [k] of run('TABS')){run(`openEditor('c1','${k}')`);check('editor/'+k)}
 run("openEditor('c1','traits')");run("pickLink('trait')");check('picker trait');click(reg.sheet,'Разговорчивость');click(reg.sheet,'Готово');check('after picker');
 run("openEditor('c1','arch')");run("pickLink('archetype')");check('picker arch');run('closeSheet()');
 run("go('worlds')");click(reg.view,'Правила');check('rules sheet');run('closeSheet()');
 run("go('chars')");run("newChar('w1')");check('newChar');run('closeSheet()');
 run("go('worlds')");run("editWorld()");check('editWorld');run('closeSheet()');

 run("go('ai')");check('ai screen');
 run("go('events')");check('events screen');
 run("openEditor('c1','memory')");check('editor/memory');
 run("openEditor('c1','model')");check('editor/model');
 run("connForm()");check('connForm new');run('closeSheet()');
 run("connForm({id:'k1',name:'Groq',provider:'groq',format:'openai_chat',base_url:'https://x',auth_type:'bearer',auth_header:'',extra_headers:'{}',model:'m',timeout_ms:60000,price_in:0,price_out:0,has_key:true})");check('connForm edit');run('closeSheet()');
 run("worldPicker()");check('worldPicker');run('closeSheet()');
 run("logSheet()");check('logSheet');run('closeSheet()');
 run("selfTestSheet()");check('selfTestSheet');run('closeSheet()');
 run("openEditor('c1','memory')");run("addKnowledgeSheet()");check('addKnowledgeSheet');run('closeSheet()');
 run("consistencySheet()");check('consistencySheet');run('closeSheet()');
 run("expandSheet('s1')");check('expandSheet');run('closeSheet()');
 run("tellSheet({id:'k1',content:'Лера выпила чай'})");check('tellSheet');click(reg.sheet,'Андрей');console.log('tell called:',calls.includes('tellKnowledge'));
 run("eventForm({id:'w1',name:'M'},[{id:'c1',name:'Лера'},{id:'c2',name:'Андрей'}])");check('eventForm');run('closeSheet()');
 run("go('chars')");run("newChar('w1')");check('newChar with AI section');run('closeSheet()');

 run("go('sim')");check('sim screen');click(reg.view,'Сделать шаг');console.log('sim step called:',calls.includes('simControl'));
 run("clearInterval(simTimer)");
 run("go('graph')");check('graph (text)');
 run("go('home')");check('home hero');
 run("go('worlds')");click(reg.view,'Локации');check('locationsSheet');run('closeSheet()');
 run("openEditor('c1','habits')");check('editor/habits with schedule');
 run("openEditor('c1','state')");check('editor/state with legend');
 run("openEditor('c1','traits')");check('editor/traits with scale');
 run("go('ai')");check('ai grouped models');
 run("addModelSheet({id:'k1',name:'Groq'})");check('addModelSheet');run('closeSheet()');
 run("charSheet([{id:'c1',name:'Лера',is_player:true,location_id:'l1',location:'Кафе',activity:'Пьёт чай',kind:'leisure',mood:'joy',moodLevel:40,needs:{sleep:12,food:70,social:40},emotions:{joy:40}},{id:'c2',name:'Андрей',location_id:'l1',location:'Кафе',activity:'Встречает друзей',kind:'social',mood:'',moodLevel:0,needs:{},emotions:{}},{id:'c3',name:'Боря',location_id:null,location:'',activity:'',kind:'idle',mood:'anger',moodLevel:30,needs:{},emotions:{anger:30}}])");check('charSheet');run('closeSheet()');
 run("go('more')");check('more menu');
 // разбор ответов ИИ в разных форматах
 const P=x=>run('parseJsonLoose('+JSON.stringify(x)+')');
 const ok1=P('Вот профиль: ```json\n{"name":"Лера","traits":[{"name":"Умение слушать","value":70},],}\n``` Надеюсь, подойдёт!');
 console.log('messy json parsed:',ok1.name==='Лера'&&ok1.traits.length===1);
 const ok2=P('<think>{не json}</think>{"name":"Боря","goals":["а"]}');console.log('think stripped:',ok2.name==='Боря');
 const ok3=P('{"name":"Обрыв","traits":[{"name":"Эрудиция","value":80},{"name":"Логи');console.log('truncated json repaired:',ok3.name==='Обрыв'&&ok3.traits.length>=1);
 const ok4=P('{“name”: “Кавычки”, “role”: “маг”}');console.log('smart quotes:',ok4.name==='Кавычки');
 let thrown=false;try{P('просто текст без json')}catch(e){thrown=true}console.log('no json -> error:',thrown);
 console.log('traits as object map:',JSON.stringify(run("entriesOf({'Умение слушать':70,'Эрудиция':'55'},['name'])")));
 console.log('traits as strings:',JSON.stringify(run("entriesOf(['Эрудиция: 80','Логичность (60)','Харизма'],['name'])")));
 console.log('fuzzy trait:',run("findTrait('умение слушать')?.name"),'|',run("findTrait('Эрудированность')?.name"),'|',run("findTrait('харизма')?.name"),'|',run("findTrait('несуществующая ерунда')"));
 console.log('archetype by russian name/id:',run("findArch('Тсундэре')?.id"),'|',run("findArch('tsundere')?.id"),'|',run("findArch('Лидер')?.id"),'|',run("findArch('Тсундэрэ')?.id"));

 run("go('sim')");check('sim with player panel');
 click(reg.view,'Идти');console.log('player move:',calls.includes('playerAction'));
 run("playerDraft.say='Привет'");
 run("go('ai')");check('ai with free api card');click(reg.view,'Получить ключ');console.log('open url called:',calls.includes('openUrl'));
 click(reg.view,'Применить лимиты');console.log('limits applied:',calls.includes('setBudget'));
 click(reg.view,'Добавить подключение');check('connForm from preset');run('closeSheet()');
 run("openEditor('c1','main')");check('editor main with player toggle');
 run("openEditor('c1','habits')");
 handlers.listSchedule=()=>[]; run("openEditor('c1','habits')");check('habits with typical day button');click(reg.view,'Подставить типичный день');console.log('typical day added blocks:',calls.filter(c=>c==='addScheduleBlock').length);
 console.log('plural:',run("plural(1,'персонаж','персонажа','персонажей')"),run("plural(3,'персонаж','персонажа','персонажей')"),run("plural(11,'персонаж','персонажа','персонажей')"));
 run("go('worlds')");click(reg.view,'Копия');console.log('copyWorld called:',calls.includes('copyWorld'));
 run("go('settings')");click(reg.view,'Открыть отчёт');check('diag sheet');run('closeSheet()');
 handlers.listCharacters=()=>({world:{id:'w1',name:'Мир'},characters:Array.from({length:8},(_,i)=>({...chars[0],id:'x'+i,name:'Перс'+i}))});
 run("go('chars')");check('chars>5 with search');
 run("go('home')");check('home with checklist');
 run("go('chars')");let sq=null;walk(reg.view,n=>{if(!sq&&n.tag==='input')sq=n});sq.value='Перс3';sq.ls.input.forEach(f=>f({}));let cnt=0;walk(reg.view,n=>{if(n.nodeType===1&&n.className.includes('card tap'))cnt++});console.log('search shows',cnt,'(expected 1)');
 run("openEditor('c1','main')");

 // автосохранение
 let inp=null;walk(reg.view,n=>{if(!inp&&n.tag==='input'&&n.attrs.type==='text')inp=n});inp.value='Лера2';inp.ls.input.forEach(f=>f({}));
 (async()=>{
   run("go('ai')"); click(reg.view,'Проверить'); await new Promise(r=>setTimeout(r,80));
   console.log('testConn finished ok (toast):', reg.toast.text);
   await run("profileFromAI('w1','Лера — любопытная студентка, любит книги и тишину')"); 
   let found=false; walk(reg.sheet,n=>{ if(n.nodeType===3&&n.text.includes('Предварительный профиль')) found=true; });
   console.log('profile preview shown:',found);
   let txt=''; walk(reg.sheet,n=>{ if(n.nodeType===3) txt+=n.text+'|'; });
   console.log('preview has assumption warning:',txt.includes('Возраст не указан'),'| skipped unknown trait mentioned:',txt.includes('Несуществующая'),'| known trait present:',txt.includes('Умение слушать'));
   click(reg.sheet,'Создать'); console.log('createCharacter+setLink+addGoal called:',calls.includes('createCharacter'),calls.includes('setLink'),calls.includes('addGoal'));
 })().catch(e=>{console.log('ASYNC FAIL',e.stack);process.exit(3)});

 setTimeout(()=>{console.log('calls include updateCharacter:',calls.includes('updateCharacter'));console.log(fails?('FAILS='+fails):'ALL OK, calls='+calls.length);process.exit(fails?1:0)},1500);
}catch(e){console.log('EXC',e.stack);process.exit(2)}
