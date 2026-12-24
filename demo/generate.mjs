// Generate one reproducible set for both native clients. Dates and times are
// relative to the Baghdad business date on which a fresh demo is opened.
import {writeFileSync, readFileSync} from 'node:fs'
import assert from 'node:assert/strict'
let seed = 271223
function int(min, max) {
  seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0
  return min + Math.floor((seed / 4294967296) * (max - min + 1))
}
const pick = a => a[int(0, a.length-1)]
const phones = new Set()
function phone() {
  let n
  do n = '0771' + String(int(0,9999999)).padStart(7,'0')
  while (phones.has(n))
  phones.add(n)
  return n
}
const day = d => '@d' + d
const time = (d, minute = 480) => '@t' + (d*1440 + minute)
const names = ['وليد محمود','سيف عدنان','عمر فاضل','ليث خالد','علي نزار']
const users = names.map((fullName,i) => ({id:'manager'+i, fullName, email:['waleed','saif','omar','laith','ali'][i]+'@users.makhzan.invalid', phone:phone(), role:'manager', devices:2}))
const permissions = ['products','sales','purchases','trucks','customers','payments'].flatMap(k=>['view','create','edit','delete'].map(op=>k+'.'+op))
permissions.push('reminders.send','reminders.manage','finance.view','reports.view','settings.edit','users.manage')
const products = [
  ['بطل 500ml',200,1750,2250],['بطل 420ml',220,1500,2000],['بطل 330ml',143,1250,1750],
  ['بطل 1.5L سولاف',140,2250,3000],['كاسة سولاف',90,2750,3500],['دبة 15L',48,1500,2250],
  ['كولا 2 لتر',50,5500,6750],['كولا 330ml',80,7500,9000],['كاسة ضفاف 2',100,2250,3000],
  ['كاسة الضيف',75,2500,3250],['كاسة الابن',90,2500,3250],['قنينة مياه 250ml',180,1500,2000],
  ['مياه غازية 330ml',96,4750,6000],['عصير برتقال',100,4250,5500],['عصير تفاح',100,4250,5500],
  ['عصير رمان',100,4500,5750],['دبة 5 لتر',84,2000,2750],['مياه 1 لتر',144,2250,3000],
  ['عصير مانجو',100,4250,5500],['مشروب ليمون',80,5250,6500],['مياه 600ml',165,1750,2500],
  ['كاسة نبع 200ml',90,2500,3250],
].map(([name,perPallet,buyPrice,sellPrice],i)=>({id:'P'+(101+i),name,perPallet,buyPrice,sellPrice,
  unit:i===5?'دبة':'كارتون',minStock:60,color:['#147CBA','#229D91','#D28A25','#574BA5','#2A75B8'][i%5],updatedAt:time(-99)}))
const areas = ['المجموعة الثقافية','حي النور','الزهور','الدواسة','حي الجامعة','حي المثنى','الدركزلية','حي المهندسين','الفيصلية','حي العربي','حي الأندلس','الغابات','حي الضباط']
const groups = [
  ['مطعم','موائد الحدباء|تنور الشمال|ليالي دجلة|سفرة الدار|مشاوي النهر|مذاق الرافدين|سما الموصل|سفرة زمان'],
  ['كوفي','ليل البن|رواق|غيمة|ساحة الورد|ركن القهوة'],
  ['كافتيريا','الطلبة|الفنار|النسيم|اللوز|الرحاب'],
  ['چايخانه','الطيبين|السماور|القلعة|أبو ريان|الديوان'],
  ['أفراد','أحمد سالم خليل|أسامة قاسم|حيدر عبدالله|مريم خضر|ليث هاشم|عبد الرحمن يونس|محمود سمير|سارة نوفل'],
  ['ملعب','نجوم الغد|الأبطال|الخماسي|التحدي'],
  ['مسبح','الأمواج|الواحة|المرجان|الينابيع'],
  ['قاعة حفلات','أمسيات|البيلسان|التاج|الربيع'],
  ['قاعة أعراس','لؤلؤة الشمال|قصر الندى|ليلة العمر|الألماس|زهرة نينوى|أضواء المدينة'],
  ['مكتب','الصفوة للسفر|رواد الهندسة|الهدى للعقار|الأفق للنقل|سما للتجارة'],
  ['أسواق','أبو زيد|الروابي|الميدان|شمس الصباح|اليسر|البركة|المروة|أطياف'],
  ['صيرفة','الميزان|دنانير|الذهبي|جسر المدينة'],
  ['مرطبات','الكرز|رمانة|التوت|الفصول|ثلج ونعناع'],
  ['معمل','البيادر للخبز|الصفا للألبان|الفرات للبلاستيك|بلور للثلج|السنابل للحلويات'],
]
const customers=[]
for (const [category,labels] of groups) for (const label of labels.split('|')) {
  const area=pick(areas), i=customers.length
  customers.push({id:'C'+(10001+i),name:category==='أفراد'?label:category+' '+label,category,area,
    address:area+'، شارع '+int(1,38)+'، بناية '+int(2,96),phone:phone(),paymentTermDays:pick([5,7,10,14]),
    creditLimit:pick([1500000,2000000,3000000]),updatedAt:time(-98,int(500,1020))})
}
const trucks=[], transactions=[], payments=[], bookings=[], events=[]
const balance=customers.map(()=>0), stock=products.map(()=>0)
let sequence=0
const receipt=()=> 'S-'+String(++sequence).padStart(4,'0')
const event=(table,row,headline,detail)=>{
  const actor=pick(names)
  events.push({id:String(events.length+1),actor,at:row.updatedAt,table,op:'insert',label:row.party||row.name||row.truckNo||'',
    rowId:row.id,customerId:row.customerId||'',truckId:row.truckId||'',headline:headline.replace('%',actor),detail})
}
const drivers=['عادل صالح','خالد يوسف','ياسر طارق','جاسم خضر','مصطفى رشيد','وليد أمين','نور حسين','كرم صابر','فراس نجم','همام سعيد']
const arrivals=[-96,-88,-79,-68,-57,-45,-34,-22,-10,-2]
for(let d=-96;d<=0;d++) {
  const n=arrivals.indexOf(d)
  if(n>=0) {
    const id='T'+(201+n),updatedAt=time(d,420+n*5)
    const expenses=['أجور التنزيل','أجور الرافعة','تحميل ونقل داخلي'].slice(0,int(2,3)).map((description,i)=>({id:id+'-E'+i,description,amount:5000*int(3,10),updatedAt}))
    const t={id,truckNo:String(501+n),plate:pick(['نينوى','أربيل','دهوك'])+' '+int(10000,99999),
      driverName:drivers[n],driverPhone:phone(),supplier:pick(['معمل نبع الجبل','شركة الوديان','مخازن السهل','معمل مياه الروضة']),
      arrivedOn:day(d),arrivedTime:'07:'+String(n*5).padStart(2,'0'),freightCost:25000*int(7,15),
      otherCosts:expenses.reduce((s,e)=>s+e.amount,0),extra:{purchasedOn:day(d-1),expenses},updatedAt}
    trucks.push(t)
    event('trucks',t,'سجّل % وصول التريلة '+t.truckNo,t.supplier+' · '+t.driverName)
    for(let i=0;i<11;i++) {
      const j=(n*11+i)%products.length, p=products[j], qty=p.perPallet*(n<2?1:int(2,4))
      stock[j]+=qty
      transactions.push({id:id+'-'+p.id,type:'buy',productId:p.id,truckId:id,qty,price:p.buyPrice,
        party:t.supplier,date:day(d),updatedAt:time(d,475+i)})
    }
  }
  // Each group starts buying on a different day. Pay older invoices only in part.
  const due=customers.map((_,i)=>i).filter(i=>d===-[94,69,39,19,5][i%5]+Math.floor(i/5)%4)
  const eligible=customers.map((_,i)=>i).filter(i=>d>=-[94,69,39,19,5][i%5]+Math.floor(i/5)%4)
  if(!eligible.length) continue
  const count=int(3,7)
  for (let s=0;s<count;s++) due.push(pick(eligible))
  for (const [idx,i] of due.entries()) {
    const c=customers[i], options=stock.map((v,j)=>({v,j})).filter(x=>x.v>=6)
    assert.ok(options.length)
    const {v,j}=pick(options),p=products[j]
    const qty=Math.min(v,int(6,38)), price=p.sellPrice-pick([0,0,0,250]),total=qty*price
    const paidAmount=balance[i]===0?0:pick([0,Math.floor(total/2000)*1000,total,total])
    const tx={id:'S'+(transactions.length+1),type:'sell',productId:p.id,qty,price,paidAmount,customerId:c.id,
      party:c.name,date:day(d),receiptNo:receipt(),updatedAt:time(d,510+idx*16)}
    transactions.push(tx)
    stock[j]-=qty
    balance[i]+=total-paidAmount
    event('transactions',tx,'سجّل % بيعاً إلى '+c.name,p.name+' × '+qty+' · '+total.toLocaleString('en-US')+' د.ع')
  }
  for(const i of eligible.filter(i=>i%6!==0 && balance[i]>=35000 && int(1,12)===1)) {
    const c=customers[i],amount=Math.floor(balance[i]*int(3,7)/10000)*1000
    const pay={id:'D'+(payments.length+1),customerId:c.id,amount,date:day(d),kind:'payment',
      method:pick(['cash','cash','transfer']),receiptNo:receipt(),updatedAt:time(d,1000+i)}
    payments.push(pay)
    balance[i]-=amount
    event('payments',pay,'استلم % تسديداً من '+c.name,amount.toLocaleString('en-US')+' د.ع')
  }
}
for(const [i,c] of customers.filter(c=>c.category.startsWith('قاعة')).entries()){
  const lines=[products[i%3],products[4+i%2]].map(p=>({productId:p.id,name:p.name,qty:int(12,38),price:p.sellPrice}))
  bookings.push({id:'B'+i,customerId:c.id,name:c.name,phone:c.phone,location:c.address,date:day(i*2+1),
    time:pick(['15:30','16:00','17:30','18:00']),payment:i%2?'cash':'debt',lines,actor:pick(names),updatedAt:time(-1,900+i)})
}
assert.ok(stock.every(q=>q>0))
assert.ok(balance.every(q=>q>0))
assert.equal(new Set(customers.map(c=>c.name)).size,customers.length)
assert.ok([...phones].every(n=>/^0771\d{7}$/.test(n)))
const database={version:2,deviceId:'bakir-show',settings:{shopName:'مخزن ئاڤا',updatedAt:time(0,0)},products,customers,trucks,transactions,payments,bookings}
const chat=['صباح الخير، شنو وضع التريلات؟','آخر تريلة وصلت وتم تنزيل البضاعة.','تم تدقيق الكميات وتسجيل المصروفات.','راجعوا حجوزات القاعات للأسبوع الجاي.','تم، جهزنا قائمة التوصيل.'].map((body,i)=>({
  id:'msg'+i,sender:users[i].id,name:names[i],body,at:time(-1,580+i*8),cursor:'0'+i}))
const team={users,permissions,activity:events.slice(-70).reverse(),chat}
for(const [name,obj] of Object.entries({database,team})){
  const path=new URL('./assets/'+name+'.json',import.meta.url), json=JSON.stringify(obj)+'\n'
  if(process.argv.includes('--check'))assert.equal(readFileSync(path,'utf8'),json)
  else writeFileSync(path,json)
}
console.log({customers:customers.length,products:products.length,trucks:trucks.length,sales:transactions.filter(t=>t.type==='sell').length,
  payments:payments.length,bookings:bookings.length,totalDebt:balance.reduce((a,b)=>a+b),stock:stock.reduce((a,b)=>a+b),stockValue:stock.reduce((v,q,i)=>v+q*products[i].buyPrice,0)})
