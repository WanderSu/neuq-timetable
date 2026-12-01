(() => {
  const weeks=(a,b)=>{const r=[];for(let i=a;i<=b;i++)r.push(i);return r;};
  const C=(name,day,start,span,place,teacher,weeksArr,code)=>({name,day,start,span,place,teacher,weeks:weeksArr,code});
  const std=[
    C('焊接结构',1,7,6,'工学馆 215','王立军',weeks(1,16),'ME301'),
    C('金属液态成形原理',2,1,2,'工学馆 610','李海涛',weeks(1,16),'ME302'),
    C('PLC 系统及应用',2,5,2,'工学馆 610','张国栋',weeks(1,14),'ME303'),
    C('材料成型设备',3,1,2,'工学馆 308','赵敏',weeks(1,16),'ME304'),
    C('焊接方法与设备',3,5,2,'工学馆 215','王立军',weeks(1,16),'ME305'),
    C('材料成型原理',4,3,2,'工学馆 401','刘洋',weeks(1,16),'ME306'),
    C('工程材料',4,7,2,'工学馆 302','陈晓东',weeks(1,16),'ME307'),
    C('焊接冶金',5,1,2,'工学馆 215','王立军',weeks(1,12),'ME308'),
    C('体育（三）',5,5,2,'东田径场','孙鹏',weeks(1,16),'PE103'),
    C('形势与政策',6,3,2,'教学主楼 201','周文',weeks(1,8),'SZ101')
  ];
  const grades={ts:Date.now(),gpa:'3.67',rows:[
    {term:'2024-2025-1',code:'ME101',name:'高等数学（一）',cat:'必修',credit:'5',score:'92',final:'92',gp:'4.2',status:''},
    {term:'2024-2025-1',code:'ME102',name:'工程制图',cat:'必修',credit:'3',score:'88',final:'88',gp:'3.8',status:''},
    {term:'2024-2025-1',code:'ME103',name:'大学英语（一）',cat:'必修',credit:'4',score:'85',final:'85',gp:'3.5',status:''},
    {term:'2024-2025-1',code:'SZ101',name:'思想道德与法治',cat:'必修',credit:'3',score:'优秀',final:'优秀',gp:'4.5',status:''},
    {term:'2024-2025-2',code:'ME111',name:'高等数学（二）',cat:'必修',credit:'5',score:'86',final:'86',gp:'3.6',status:''},
    {term:'2024-2025-2',code:'ME112',name:'大学物理（一）',cat:'必修',credit:'4',score:'79',final:'79',gp:'2.9',status:''},
    {term:'2024-2025-2',code:'ME113',name:'金属材料学',cat:'必修',credit:'3',score:'90',final:'90',gp:'4.0',status:''},
    {term:'2025-2026-1',code:'ME201',name:'理论力学',cat:'必修',credit:'4',score:'83',final:'83',gp:'3.3',status:''},
    {term:'2025-2026-1',code:'ME202',name:'材料科学基础',cat:'必修',credit:'4',score:'91',final:'91',gp:'4.1',status:''},
    {term:'2025-2026-1',code:'GE101',name:'艺术与审美',cat:'通识选修',credit:'2',score:'良好',final:'良好',gp:'3.5',status:''},
    {term:'2025-2026-2',code:'ME211',name:'机械设计基础',cat:'必修',credit:'4',score:'81',final:'81',gp:'3.1',status:''},
    {term:'2025-2026-2',code:'ME212',name:'电弧焊基础',cat:'必修',credit:'3',score:'合格',final:'合格',gp:'',status:''}
  ]};
  const exams=[
    {id:'e1',name:'材料成型设备',date:'2026-12-21',start:'09:00',end:'11:00',room:'工学馆 308',type:'期末',note:'闭卷'},
    {id:'e2',name:'焊接结构',date:'2026-12-24',start:'14:00',end:'16:00',room:'工学馆 215',type:'期末',note:''},
    {id:'e3',name:'PLC 系统及应用',date:'2026-12-28',start:'09:00',end:'11:00',room:'工学馆 610',type:'期末',note:'可带计算器'}
  ];
  const DB={ts:Date.now(),base:{term:'2026-2027-1',semId:'2026-2027-1',semName:'2026-2027学年第一学期',
      week1:'2026-08-31',sid:'202411376',name:'苏同学',totalWeeks:18,curWeek:14},
    std,manual:[],hidden:[],courses:[],cls:[],exams,grades,byTerm:{},schemaV:2};
  localStorage.setItem('neuq_app_v1', JSON.stringify(DB));
  localStorage.setItem('neuq_cfg_v1', JSON.stringify({theme:'light',remind:true,lead:10}));
  return 'seeded';
})()
