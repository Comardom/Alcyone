import Fastify from "fastify";
import { DatabaseSync } from "node:sqlite";
import { randomUUID, timingSafeEqual } from "node:crypto";
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/streamableHttp.js";
import { z } from "zod";

const { MUSE_TOKEN, PHONE_TOKEN } = process.env;
if (!MUSE_TOKEN || !PHONE_TOKEN || MUSE_TOKEN === PHONE_TOKEN ||
    [MUSE_TOKEN, PHONE_TOKEN].some(t => !/^[A-Za-z0-9_-]{32,128}$/.test(t))) {
  throw Error("Set separate MUSE_TOKEN and PHONE_TOKEN (32–128 base64url characters)");
}
const db = new DatabaseSync(process.env.DB_PATH ?? "bridge.sqlite");
db.exec(`CREATE TABLE IF NOT EXISTS imports (
  id TEXT PRIMARY KEY, request_id TEXT UNIQUE NOT NULL, payload TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'pending', detail TEXT NOT NULL DEFAULT '',
  created TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP, finished TEXT
)`);
const fields = "id, request_id, status, detail, created, finished";
const lookup = db.prepare(`SELECT ${fields} FROM imports WHERE request_id=?`);
const requestId = z.string().regex(/^[a-zA-Z0-9_-]{1,80}$/);
const week = z.int().min(1).max(52);
const period = z.int().min(1).max(24);
const minute = z.int().min(0).max(1439);
const schema = {
  request_id: requestId.describe("客户端生成的唯一请求编号，重试沿用原值"),
  replace: z.boolean().optional().describe("仅在用户明确要求覆盖时设 true，仅覆盖相同 start 的学期及其课程、假期和变动，新 start 新增学期"),
  start: z.iso.date().describe("第一周周一 YYYY-MM-DD"),
  weeks: week.describe("学期周数"),
  periods: z.array(z.strictObject({ start: minute, end: minute })).min(1).max(24).optional()
    .describe("按节次排列，时间为零点起分钟数，省略则沿用手机设置"),
  lessons: z.array(z.strictObject({
    name: z.string().trim().min(1).max(200), day: z.int().min(1).max(7).describe("周一为1"),
    first: period, last: period, from: week, until: week,
    parity: z.int().min(0).max(2).describe("0每周 1单周 2双周"),
    room: z.string().max(200).optional(), teacher: z.string().max(200).optional(),
    color: z.int().min(0).max(7).optional()
  })).min(1).max(500)
};
function result(value: unknown, isError = false) {
  if (!isError && value && typeof value === "object" && "status" in value) {
    const row = value as Record<string,unknown>;
    if (row.status==="pending") row.hint="等待手机前台执行，稍后用 get_operation_status 查询同一 request_id";
    if (typeof row.detail==="string" && row.detail.startsWith("{")) {
      try { row.detail=JSON.parse(row.detail); } catch { /* plain detail */ }
    }
  }
  return { isError, content: [{ type: "text" as const, text: JSON.stringify(value) }] };
}
const title = z.string().trim().min(1).max(200);
const date = z.iso.date().refine(d=>d>="1900-01-01" && d<="2200-12-31");
const term_start = date.optional().describe("学期第一周周一 YYYY-MM-DD");
const time = z.string().regex(/^([01][0-9]|2[0-3]):[0-5][0-9]$/);
function enqueue(request_id:string, data:object) {
    const payload = JSON.stringify(data);
    if (Buffer.byteLength(payload) > 500000) return result("课表超过 500 KB", true);
    db.prepare("INSERT INTO imports(id, request_id, payload) VALUES(?,?,?) ON CONFLICT(request_id) DO NOTHING")
      .run(randomUUID(), request_id, payload);
    const row = db.prepare("SELECT payload FROM imports WHERE request_id=?").get(request_id);
    return row?.payload === payload ? result(lookup.get(request_id)) : result("该 request_id 已用于另一份课表", true);
}
function createMcp() {
  const server = new McpServer({ name: "alcyone", version: "0.1.0" });
  server.registerTool("import_timetable", {
    description: "写入一批课程到手机待同步队列，按第一周周一 start 区分学期，默认同学期合并，学期日期重叠会被拒绝。pending 表示等待手机，按 request_id 查询结果。",
    inputSchema: schema
  }, ({ request_id, start, weeks, periods, lessons, replace }) => {
    if (new Date(start).getUTCDay() !== 1 || +start.slice(0,4) < 1900 || +start.slice(0,4) > 2200)
      return result("start 必须是 1900–2200 年间的周一", true);
    if (periods?.some((p,i) => p.start >= p.end || (i > 0 && periods[i-1].end > p.start)))
      return result("periods 必须按时间递增且互不重叠", true);
    const slots = new Set<number>();
    for (const [i,l] of lessons.entries()) {
      const firstWeek = l.from + (l.parity && l.parity % 2 !== l.from % 2 ? 1 : 0);
      if (firstWeek > l.until || l.until > weeks || l.first > l.last || l.last > (periods?.length ?? 24))
        return result(`lessons[${i}] 周次、单双周或节次越界`, true);
      for (let w = firstWeek; w <= l.until; w += l.parity ? 2 : 1) {
        for (let n = l.first; n <= l.last; n++) {
          const key = (w*8 + l.day)*25 + n;
          if (slots.has(key)) return result(`lessons[${i}] 第${w}周第${n}节冲突`, true);
          slots.add(key);
        }
      }
    }
    const table = {start: Number(start.replaceAll("-", "")), weeks, periods, lessons};
    return enqueue(request_id, replace ? {tool:"import_timetable", replace, ...table} : table);
  });
  server.registerTool("get_timetable", {
    description:"只读。返回 terms 学期列表和指定 term_start 的课表、节次、变动和假期，默认按今天自动选择，日期为 YYYYMMDD，时间为零点起分钟。每次新查询使用新 request_id。",
    inputSchema:{request_id:requestId, term_start}
  }, args => enqueue(args.request_id, {tool:"get_timetable",term_start:args.term_start}));
  server.registerTool("set_school_holidays", {
    description:"写入手机校历，暂停范围内固定课程。默认追加，replace=true 替换全部假期。起止日期均包含。",
    inputSchema:{request_id:requestId, term_start, replace:z.boolean().optional(),
      holidays:z.array(z.strictObject({name:title, from:date, until:date})).max(100)}
  }, ({request_id,...args}) => {
    if (args.replace && !args.term_start) return result("替换假期需要指定 term_start",true);
    if ((!args.replace && !args.holidays.length) || args.holidays.some(h=>h.from>h.until))
      return result("请检查假期起止日期或空列表",true);
    return enqueue(request_id,{tool:"set_school_holidays",...args});
  });
  server.registerTool("adjust_course", {
    description:"单次调课 move、停课 cancel 或加课 add。调停课使用 get_timetable 返回的固定课程 id 和原日期 source_date。调课和加课填写目标 date、first、last。加课必填 name。",
    inputSchema:{request_id:requestId, term_start, action:z.enum(["move","cancel","add"]),source_id:z.string().max(128).optional(),
      source_date:date.optional(), date:date.optional(), first:period.optional(), last:period.optional(),
      name:title.optional(),room:z.string().max(200).optional(),teacher:z.string().max(200).optional()}
  }, ({request_id,...args})=>{
    if (args.action!=="add" && (!args.source_id || !args.source_date)) return result("缺少原课程 ID 或日期",true);
    if (args.action==="add" && !args.name) return result("缺少课程名",true);
    if (args.action!=="cancel" && (!args.date || !args.first || !args.last || args.last<args.first))
      return result("请检查目标日期与节次",true);
    return enqueue(request_id,{tool:"adjust_course",...args});
  });
  server.registerTool("create_event", {
    description:"写入手机日程。日期按手机当地日期，时间为 HH:mm。全天省略 start 和 end，跨日使用 end_date。",
    inputSchema:{request_id:requestId,title,date,start:time.optional(),end_date:date.optional(),end:time.optional(),
      location:z.string().max(500).optional(),notes:z.string().max(2000).optional()}
  }, ({request_id,...args})=>{
    const last=args.end_date ?? args.date;
    if (last<args.date || (args.end && !args.start) || (args.start && !args.end && last!==args.date) ||
        (last===args.date && args.start && args.end && args.start>=args.end)) return result("日程起止时间错误",true);
    return enqueue(request_id,{tool:"create_event",...args});
  });
  server.registerTool("list_events", {
    description:"只读。查询手机指定日期范围内日程，含起止日，最多31天。每次新查询使用新 request_id。",
    inputSchema:{request_id:requestId,from:date,until:date}
  }, ({request_id,...args})=>{
    if(args.until<args.from || Date.parse(args.until)-Date.parse(args.from)>30*86400000) return result("范围须为1至31天",true);
    return enqueue(request_id,{tool:"list_events",...args});
  });
  server.registerTool("create_alarm_series", {
    description:"创建一次连环闹钟日程，手机当地时间，interval 为分钟，count 含首次。system 使用手机时钟发送队列，app 使用应用内响铃。applied 仅表示手机保存。",
    inputSchema:{request_id:requestId,title,date,start:time,interval:z.int().min(1).max(1439),
      count:z.int().min(1).max(1440),target:z.enum(["system","app"])}
  }, ({request_id,...args})=>{
    if((args.count-1)*args.interval>=1440) return result("整组跨度必须小于24小时",true);
    return enqueue(request_id,{tool:"create_alarm_series",...args});
  });
  server.registerTool("cancel_operation", {
    description:"立即取消尚未被手机领取的 pending 请求。使用原 request_id。重复取消返回 cancelled，已领取或已完成会拒绝。",
    inputSchema:{request_id:requestId}
  }, ({request_id}) => {
    db.prepare("UPDATE imports SET status='cancelled',detail='已取消',finished=CURRENT_TIMESTAMP WHERE request_id=? AND status='pending'")
      .run(request_id);
    const row = lookup.get(request_id);
    if (!row) return result("未找到此请求",true);
    if (row.status !== "cancelled") return result({request_id,status:row.status,error:"仅可取消 pending 请求"},true);
    return result(row);
  });
  server.registerTool("get_operation_status", {
    description: "只读，按 request_id 查询 pending、processing、applied、rejected 或 cancelled 状态。",
    inputSchema: {request_id: requestId}
  }, ({request_id}) => {
    const row = lookup.get(request_id);
    return row ? result(row) : result("未找到此请求", true);
  });
  return server;
}

const app = Fastify({logger:false});
app.addHook("onRequest", async (req, reply) => {
  const expected = Buffer.from("Bearer " + (req.routeOptions.url === "/mcp" ? MUSE_TOKEN : PHONE_TOKEN));
  const supplied = Buffer.from(req.headers.authorization ?? "");
  if (req.headers.origin || req.url.includes("?") || supplied.length !== expected.length || !timingSafeEqual(supplied, expected))
    return reply.code(401).send({error:"Unauthorized"});
  reply.header("cache-control", "no-store");
});
app.post("/mcp", async (req, reply) => {
  const server = createMcp();
  const transport = new StreamableHTTPServerTransport({sessionIdGenerator:undefined, enableJsonResponse:true});
  await server.connect(transport);
  reply.hijack();
  reply.raw.on("close", () => void server.close());
  await transport.handleRequest(req.raw, reply.raw, req.body);
});
app.get("/mcp", async (_, reply) => reply.code(405).header("Allow","POST").send());
app.get("/api/v1/next", async (req, reply) => {
  // Single device: redeliver the head until its durable receipt arrives.
  // Claim and cancellation compete on the same pending state in SQLite.
  if (req.headers["x-alcyone-version"] !== "3") return reply.code(426).send({error:"请更新 Alcyone 以支持多学期"});
  const row = db.prepare(`UPDATE imports SET status='processing' WHERE rowid=(
    SELECT rowid FROM imports WHERE status IN ('pending','processing') ORDER BY rowid LIMIT 1
  ) RETURNING id,payload`).get();
  if (!row) return {operation:null};
  const table = JSON.parse(String(row.payload));
  return {operation:{id:row.id, table}};
});
app.post("/api/v1/ack", async (req, reply) => {
  const parsed = z.strictObject({id:z.uuid(),status:z.enum(["applied","rejected"]),detail:z.string().max(600000)}).safeParse(req.body);
  if (!parsed.success) return reply.code(400).send({error:"Invalid receipt"});
  const {id,status,detail} = parsed.data;
  db.prepare("UPDATE imports SET status=?,detail=?,finished=CURRENT_TIMESTAMP WHERE id=? AND status='processing'").run(status,detail,id);
  const row = db.prepare("SELECT status FROM imports WHERE id=?").get(id);
  if (row?.status !== status) return reply.code(409).send({error:"Unknown or conflicting receipt"});
  return {status};
});
await app.listen({host:"127.0.0.1",port:Number(process.env.PORT ?? 18761)});
