# Muse 同步测试

在本机 Alcyone 仓库执行 `cd server && npm ci && npm test`，需要 Node 24。测试使用本机回环地址、临时凭证和内存数据库。

## Ansible

部署依赖现有 Natare 的 HTTPS 站点、normalMe 用户、npm 和 /usr/local/bin/pm2。
从 ~/AnsibleProjects/alma 执行以下命令会部署到 flex-host。

```sh
./run.sh manage_webpage/alcyone/alcyone-deploy.yaml
```

主剧本在 Alcyone/deploy/ansible/deploy.yaml。更换已有 HTTPS 站点可传 -e domain=新域名。
剧本向站点配置插入 /alcyone/ 路由。Natare 重新生成站点配置后需重跑此剧本。
SQLite 和两份独立凭证保存在 /var/lib/alcyone，重复部署沿用。凭证文件 bridge.env 仅在服务器本地安全查看，勿发送至聊天。

## 验收

1. 手机添加课程表组件。在设置 → AI 与同步 → Muse 同步填入 https://comardom.top/alcyone 和 PHONE_TOKEN，保存。
2. 在 Muse 自定义连接器设置 https://comardom.top/alcyone/mcp，选择 Bearer，安全录入 MUSE_TOKEN。刷新并审核下列九个工具。
3. 请 Muse 先用 get_operation_status 查询一个不存在的编号，预期得到“未找到此请求”。然后提供一学期课表和第一周周一日期，要求调用 import_timetable，保留 request_id。示例仅适合空课表或学期相符的设备。

```json
{"request_id":"demo-001","start":"2026-12-28","weeks":20,"lessons":[{"name":"实验","day":2,"first":3,"last":4,"from":1,"until":20,"parity":1,"room":"5104"}]}
```

4. 手机前台每15秒取一条，也可立即同步。Muse 用相同 request_id 查询 get_operation_status。pending 等待手机，processing 手机已领取，applied 已执行，rejected 查看 detail，cancelled 已取消。重试相同内容沿用原编号，修正后使用新编号。
5. 空表采用传入学期，省略 periods 时沿用手机节次。按 start 区分学期。新日期新增学期，学期区间重叠会整批拒绝。测试版只面向一部手机，服务器 SQLite 保留提交内容和回执。

## Muse 联测

升级手机与服务端后，所有工具都使用 request_id。查询也通过手机执行，每次新查询用新编号，轮询原编号用 get_operation_status。查询结果位于 detail，服务端保留结果。日期输入 YYYY-MM-DD，时间输入手机当地 HH:mm。

- get_timetable 返回 terms 摘要列表，默认按今天选择学期，term_start 可指定第一周周一。响应日期为 YYYYMMDD。
- import_timetable 默认合并。明确要求覆盖时，完整课表加 replace=true，校验成功后仅替换相同 start 学期的课程、变动和假期。此前已被拒绝的请求请换新编号。手机也能从课程表设置手动清空。
- set_school_holidays 接收 holidays 数组，每项含 name、from、until，限学期内。默认按首个假期定位学期，replace=true 须附 term_start，替换指定学期全部假期。
- adjust_course 以 action=move/cancel/add 调整一次课。移动和停课传 source_id、source_date。移动和加课传 date、first、last。加课必填 name。
- create_event 使用 title、date，可选 start、end、end_date、location、notes。
- list_events 使用 from、until，最多31天。
- create_alarm_series 使用 title、date、start、interval、count、target。system 加入系统时钟发送队列，app 使用应用内响铃。响铃需真机验证。
- get_operation_status 查询上述请求的执行回执。
- cancel_operation 传原 request_id，立即取消 pending 请求。已领取时返回 processing，重复取消已取消的请求返回 cancelled。

新版服务端仅允许 X-Alcyone-Version 为 3 的手机领取请求。更新前先关闭旧版手机应用。联测时先让 Muse 在手机关闭时提交只读查询，使用原编号取消，确认 cancelled，再打开新版本手机并提交真实课表。

测试时先读课表，写入后等待 applied 再发下一项。客户端使用 Muse-Alcyone-Connector/1.0 作为 User-Agent。
