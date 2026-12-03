/*
 * 东秦课表 · 教务 HTML 解析（纯函数）
 *
 * 教务返回的是老式 JSP 页面：课表是 `new TaskActivity(...)` 的 JS 片段加网格 title，
 * 成绩/考试/空教室是 <table>。这些正则以前只能靠登录后手点验证，抽出来后可以在
 * node --test 里用几段真实结构跑，改一行就能知道哪条规则被碰坏了。
 *
 * 输入永远是字符串，输出是普通对象，不依赖 DOM、localStorage 或 Net。
 */
(function (root, factory) {
  var api = factory();
  if (typeof module === 'object' && module.exports) {
    module.exports = api;
  } else {
    root.NEUQParse = api;
    root.parseGrid = api.parseGrid;
    root.parseWeeks = api.parseWeeks;
    root.decodeEnt = api.decodeEnt;
    root.stripHtml = api.stripHtml;
    root.parseTitleDetails = api.parseTitleDetails;
    root.parseExamBatches = api.parseExamBatches;
    root.parseExamTable = api.parseExamTable;
    root.parseRoomRows = api.parseRoomRows;
  }
})(this, function () {
function parseWeeks(s){
  const out=new Set();
  const toks=(s||'').replace(/，/g,',').replace(/[、；;]/g,',').split(/[,\s]+/).filter(Boolean);
  toks.forEach(t=>{
    const nums=(t.match(/\d+/g)||[]).map(Number);
    if(!nums.length) return;
    const parity=/单/.test(t)?1:(/双/.test(t)?0:null);
    if(nums.length>=2){
      for(let i=nums[0];i<=nums[1];i++) if(parity===null||i%2===parity) out.add(i);
    }else if(parity===null||nums[0]%2===parity) out.add(nums[0]);
  });
  return [...out].sort((a,b)=>a-b);
}

function decodeEnt(x){
  return (x||'').replace(/&nbsp;/g,' ').replace(/&#10;|&#xA;|&lt;br&gt;/gi,'\n')
    .replace(/&amp;/g,'&').replace(/&lt;/g,'<').replace(/&gt;/g,'>')
    .replace(/&quot;/g,'"').replace(/&#39;/g,"'");
}

function stripHtml(x){return decodeEnt((x||'').replace(/<[^>]*>/g,' ')).replace(/\s+/g,' ').trim();}

function parseTitleDetails(html){
  const out=[];
  const add=(head,tail)=>{
    const weeks=parseWeeks(tail[1]);
    if(!weeks.length) return;
    let rest=tail[2].trim();
    let place='', campus='';
    const pm=rest.match(/^(.+?\((学校本部|新校区|北戴河校区)\))\)?$/);
    if(pm){ place=pm[1]; campus=pm[2]; }
    else { place=rest.replace(/\)+$/,'').trim(); }
    place=place.replace(/\((学校本部|新校区|北戴河校区)\)/,'').trim();
    const one={name:head[1].trim(),code:head[2],teacher:head[3].trim(),weeks,place,campus};
    if(!out.some(x=>x.code===one.code&&x.teacher===one.teacher&&x.place===one.place&&x.weeks.join()===one.weeks.join())) out.push(one);
  };
  const eat=raw=>{
    let txt=decodeEnt(raw).replace(/<br\s*\/?>/gi,'\n').replace(/\\n/g,'\n')
      .replace(/（/g,'(').replace(/）/g,')').replace(/[;；]/g,'\n');
    let pending=null;
    txt.split(/\r?\n/).forEach(line=>{
      line=line.trim(); if(!line) return;
      const hm=line.match(/^(.+?)\s*\(([0-9]{6,}(?:\.\d+)?)\)\s*\(([^()]+)\)\s*$/);
      if(hm){ pending=hm; return; }
      if(!pending) return;
      const tm=line.match(/^\(([0-9][0-9\-~－,，、单双\s]*)\s*,\s*(.*)$/);
      if(!tm) return;
      add(pending,tm); pending=null;
    });
  };
  const re=/\b(?:title|data-title|original-title)="([^"]*)"/g;
  let m; while((m=re.exec(html))){ if(/\([0-9]{6,}(?:\.\d+)?\)/.test(m[1])) eat(m[1]); }
  const visible=html.replace(/<script[\s\S]*?<\/script>/gi,'').replace(/<style[\s\S]*?<\/style>/gi,'')
    .replace(/<br\s*\/?>/gi,'\n').replace(/<[^>]+>/g,'\n');
  eat(visible);
  return out;
}

function parseGrid(html){
  const pos=[]; let re=/new TaskActivity\(/g, m;
  while((m=re.exec(html))) pos.push(m.index);
  const acts=[];
  for(let k=0;k<pos.length;k++){
    const s=pos[k], e=(k+1<pos.length)?pos[k+1]:html.length;
    const pre=html.slice(Math.max(0,s-900),s);
    const cns=[...pre.matchAll(/var courseName = '([^']*)'/g)];
    const name=cns.length?cns[cns.length-1][1]:'';
    const tls=[...pre.matchAll(/var teachers = (\[.*?\]);/g)];
    const rawT=tls.length?tls[tls.length-1][1]:'';
    const recs=[...rawT.matchAll(/\{[^{}]*\}/g)].map(x=>{
      const o=x[0];
      return {name:(o.match(/name\s*:\s*["']([^"']+)["']/)||[])[1]||'',
              id:((o.match(/id\s*:\s*["']?([^,}"']+)["']?/)||[])[1]||'').replace(/["']/g,'')};
    }).filter(x=>x.name);
    const teachers=recs.length?recs.map(x=>x.name):[...rawT.matchAll(/name\s*:\s*["']([^"']+)["']/g)].map(x=>x[1]);
    /* 关键：教务的 teachers 是整门课的教师池，可能同时含汪应玲和于驰；
       actTeachers 才是这条 TaskActivity 实际安排的教师。 */
    const ats=[...pre.matchAll(/var actTeachers = (\[[^;]*\]);/g)];
    const rawA=ats.length?ats[ats.length-1][1]:'';
    const actNames=[...rawA.matchAll(/name\s*:\s*["']([^"']+)["']/g)].map(x=>x[1]);
    const line=html.slice(s,e);
    const code=(line.match(/\+"\(([^)]+)\)"/)||line.match(/"([^"]*)"\)/)||[])[1]||'';
    const place=(line.match(/"([^"]*\((?:学校本部|新校区|北戴河校区)\))"/)||[])[1]||'';
    const mask=(line.match(/"([01]{20,})"/)||[])[1]||'';
    const idx=[...line.matchAll(/index\s*=\s*(\d+)\*unitCount\+(\d+)/g)].map(x=>[+x[1],+x[2]]);
    if(!idx.length||!name) continue;
    const cancelled=/停课/.test(place);
    const weeks=[]; for(let i=1;i<mask.length;i++) if(mask[i]==='1') weeks.push(i);
    if(!weeks.length) continue;
    let teacher=(actNames.length?actNames:teachers).join('、');
    const tRef=[...line.matchAll(/teachers\[(\d+)\]/g)].map(x=>+x[1]).filter(i=>recs[i]);
    if(tRef.length) teacher=[...new Set(tRef.map(i=>recs[i].name))].join('、');
    acts.push({
      name, code, teacher,
      place:place.replace(/\((学校本部|新校区|北戴河校区)\)/,''),
      campus:(place.match(/\((学校本部|新校区|北戴河校区)\)/)||[])[1]||'',
      day:idx[0][0]+1, start:Math.min(...idx.map(x=>x[1]))+1, span:idx.length, weeks,
      cancelled
    });
  }
  /* 停课记录与正常课次分开发：从同一天正常课次扣掉停课周，并保留灰色标记。 */
  const cancels=acts.filter(a=>a.cancelled);
  const normals=acts.filter(a=>!a.cancelled);
  if(cancels.length){
    cancels.forEach(c=>{
      const hit=normals.filter(a=>a.name===c.name&&a.code===c.code&&a.day===c.day&&
        a.start<=c.start+c.span-1&&c.start<=a.start+a.span-1);
      hit.forEach(a=>{ a.weeks=a.weeks.filter(w=>!c.weeks.includes(w)); });
      if(hit[0]&&hit[0].place) c.place=hit[0].place;
    });
  }
  const merged=normals.filter(a=>a.weeks.length).concat(cancels);
  acts.length=0; merged.forEach(a=>acts.push(a));
  /* 网格单元格的 title 里有「课程(代码) (教师) / (周次,教室(校区))」，
     用它按 代码+教室+周次重叠 校正每条课次的教师。 */
  const details=parseTitleDetails(html);
  if(details.length){
    const rn=x=>(x||'').replace(/[()（）\s]/g,'').replace(/学校本部|新校区|北戴河校区/g,'');
    acts.forEach(a=>{
      const nm=x=>(x||'').replace(/[（(][^)）]*[)）]/g,'').trim();
      const cands=details.filter(d=>{
        if(d.code&&a.code&&d.code===a.code) return true;
        return d.name&&(a.name===d.name||nm(a.name)===nm(d.name));
      });
      if(!cands.length) return;
      let best=null, bs=-1;
      cands.forEach(d=>{
        const sameRoom=rn(d.place)&&rn(d.place)===rn(a.place);
        const ov=d.weeks.filter(w=>a.weeks.includes(w)).length;
        const score=(sameRoom?1000:0)+ov*10+(d.weeks.length===a.weeks.length?5:0);
        if((sameRoom||cands.length===1)&&score>bs){bs=score;best=d;}
      });
      if(best&&(!rn(best.place)||rn(best.place)===rn(a.place)||cands.length===1)) a.teacher=best.teacher;
    });
  }
  return acts;
}

function parseExamBatches(html){
  const block=(html.match(/<select[^>]*name="examBatch.id"[^>]*>([\s\S]*?)<\/select>/i)||[])[1]||'';
  return [...block.matchAll(/<option[^>]*value="([^"]+)"[^>]*>([\s\S]*?)<\/option>/gi)]
    .map(m=>({id:m[1],name:stripHtml(m[2])}));
}

function parseExamTable(html){
  const tables=[...html.matchAll(/<table[^>]*>[\s\S]*?<\/table>/gi)].map(m=>m[0]);
  const t=tables.find(x=>/考试日期/.test(x)&&/课程名称/.test(x));
  if(!t) return [];
  const body=(t.match(/<tbody[^>]*>([\s\S]*?)<\/tbody>/i)||[])[1]||'';
  const out=[];
  for(const rm of body.matchAll(/<tr[^>]*>([\s\S]*?)<\/tr>/gi)){
    const cs=[...rm[1].matchAll(/<td[^>]*>([\s\S]*?)<\/td>/gi)].map(x=>stripHtml(x[1]));
    if(cs.length<8) continue;
    const code=cs[0], name=cs[1], kind=cs[2], date=(cs[3].match(/\d{4}-\d{2}-\d{2}/)||[])[0];
    const tm=(cs[4].replace(/[：]/g,':').match(/(\d{1,2}:\d{2})\s*[~\-–至]\s*(\d{1,2}:\d{2})/)||[]);
    if(!name||!date||!tm.length) continue;
    const pad=x=>(x.length===4?'0'+x:x);
    const start=pad(tm[1]), end=pad(tm[2]);
    const room=cs[5]==='地点未安排'?'':cs[5];
    const seat=cs[6]==='地点未安排'?'':cs[6];
    const status=cs[7]||'';
    const note=[cs[8],room?'':'地点未安排',status&&status!=='正常'?status:'',seat?'座位 '+seat:''].filter(Boolean).join('；');
    out.push({id:'jw-'+code+'-'+date+'-'+start,name,date,start,end,room,type:/期末/.test(kind)?'期末':(kind||'考试'),note,src:'jw'});
  }
  return out;
}

function parseRoomRows(body){
  return [...body.matchAll(/<tr>\s*<td>(\d+)<\/td>\s*<td>([^<]*)<\/td>\s*<td>([^<]*)<\/td>\s*<td>([^<]*)<\/td>\s*<td>([^<]*)<\/td>\s*<td>\s*(\d*)\s*<\/td>/g)]
    .map(m=>({name:m[2].trim(),building:m[3].trim(),campus:m[4].trim(),type:m[5].trim(),cap:+m[6]}))
    .filter(r=>r.name&&r.building&&!/平台|钉钉|超星|Zoom|腾讯会议/i.test(r.name)&&!/^户外|篮球场|体育场|操场|绿地/.test(r.name));
}

  return {
    parseGrid: parseGrid,
    parseWeeks: parseWeeks,
    decodeEnt: decodeEnt,
    stripHtml: stripHtml,
    parseTitleDetails: parseTitleDetails,
    parseExamBatches: parseExamBatches,
    parseExamTable: parseExamTable,
    parseRoomRows: parseRoomRows
  };
});
