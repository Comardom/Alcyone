import test from "node:test";
import assert from "node:assert/strict";
import {spawn} from "node:child_process";
import {randomUUID} from "node:crypto";
import {setTimeout as delay} from "node:timers/promises";
import {Client} from "@modelcontextprotocol/sdk/client/index.js";
import {StreamableHTTPClientTransport} from "@modelcontextprotocol/sdk/client/streamableHttp.js";

test("MCP → Android → receipt",async t=>{
  const muse=randomUUID(), phone=randomUUID(), port=String(30000+process.pid%20000);
  const url="http://127.0.0.1:"+port;
  const child=spawn(process.execPath,["dist/index.js"],{stdio:"inherit",env:{
    MUSE_TOKEN:muse, PHONE_TOKEN:phone, DB_PATH:":memory:", PORT:port
  }});
  t.after(()=>child.kill());
  const headers=token=>({Authorization:"Bearer "+token,"Content-Type":"application/json"});
  const next=token=>fetch(url+"/api/v1/next",{headers:{...headers(token),"X-Alcyone-Version":"3"}});
  for(let i=0;i<60;i++){
    try {await next(phone); break} catch {await delay(100)}
  }
  assert.equal((await next(muse)).status,401);
  assert.equal((await fetch(url+"/mcp",{method:"POST",headers:headers(phone),body:"{}"})).status,401);
  const client=new Client({name:"test",version:"1"});
  await client.connect(new StreamableHTTPClientTransport(new URL(url+"/mcp"),{requestInit:{headers:headers(muse)}}));
  t.after(()=>client.close());
  assert.equal((await client.listTools()).tools.length,9);
  const args={request_id:"demo",start:"2026-12-28",weeks:20,lessons:[
    {day:2,first:3,last:4,from:1,until:20,parity:1,name:"实验",room:"5104"}]};
  const send=data=>client.callTool({name:"import_timetable",arguments:data});
  assert.ok((await send({...args,lessons:[...args.lessons,...args.lessons]})).isError);
  const cancel=request_id=>client.callTool({name:"cancel_operation",arguments:{request_id}});
  await send({...args,request_id:"wrong-date"});
  for(let i=0;i<2;i++) assert.equal(JSON.parse((await cancel("wrong-date")).content[0].text).status,"cancelled");
  assert.equal((await (await next(phone)).json()).operation,null);
  const pending=JSON.parse((await send(args)).content[0].text);
  assert.equal(pending.status,"pending");
  assert.equal(JSON.parse((await send(args)).content[0].text).id,pending.id);
  const {operation}=await (await next(phone)).json();
  assert.ok((await cancel("demo")).isError);
  assert.equal((await (await next(phone)).json()).operation.id,operation.id);
  assert.equal(operation.table.start,20261228);
  assert.equal(operation.table.lessons[0].room,"5104");
  for(let i=0;i<2;i++) assert.equal((await fetch(url+"/api/v1/ack",{method:"POST",headers:headers(phone),
    body:JSON.stringify({id:operation.id,status:"applied",detail:"ok"})})).status,200);
  assert.equal((await (await next(phone)).json()).operation,null);
  assert.ok((await cancel("demo")).isError);
  const status=await client.callTool({name:"get_operation_status",arguments:{request_id:"demo"}});
  assert.equal(JSON.parse(status.content[0].text).status,"applied");
  const date="2026-12-29";
  const jobs = {
    import_timetable:{...args,replace:true},
    get_timetable:{},
    set_school_holidays:{holidays:[{name:"假期",from:date,until:date}]},
    adjust_course:{action:"cancel",source_id:"lab",source_date:date},
    create_event:{date,title:"测试"},
    list_events:{from:date,until:date},
    create_alarm_series:{date,start:"07:00",interval:5,count:4,title:"闹钟",target:"app"}
  };
  for(const [name,input] of Object.entries(jobs)){
    const queued=await client.callTool({name,arguments:{...input,request_id:name}});
    assert.equal(JSON.parse(queued.content[0].text).status,"pending",name);
    assert.equal((await fetch(url+"/api/v1/next",{headers:headers(phone)})).status,426);
    const response=await fetch(url+"/api/v1/next",{headers:{...headers(phone),"X-Alcyone-Version":"3"}});
    const {operation}=await response.json();
    assert.equal(operation.table.tool,name);
    const detail=JSON.stringify({value:"课".repeat(500)});
    assert.ok((await fetch(url+"/api/v1/ack",{method:"POST",headers:headers(phone),
      body:JSON.stringify({id:operation.id,status:"applied",detail})})).ok);
    const receipt=await client.callTool({name:"get_operation_status",arguments:{request_id:name}});
    assert.deepEqual(JSON.parse(receipt.content[0].text).detail,JSON.parse(detail));
  }
});
