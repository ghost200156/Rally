# 跃场运行与测试指南

## 本地体验

JDK 17+ 与 Maven 3.9。运行以下命令后打开 [首页](http://127.0.0.1:18761/)。

```sh
mvn package
java -jar target/rally-1.0.0.jar
```

默认 H2 数据仅存在于进程内。前端随 JAR 一起部署，开发时可追加 `--spring.web.resources.static-locations=file:src/main/resources/static/`。首次访问分配体验身份，点击右上角注册可保留当前预约。手机号是账号标识，密码使用 BCrypt，登录会替换旧会话。没有真实短信、支付或手机归属验证，请使用虚构手机号和专用测试密码。仅供本机使用。

## 完整模式

完整服务地址为 [http://127.0.0.1:18763/](http://127.0.0.1:18763/)。18761 是独立的内存演示版。浏览器 Cookie 不按端口隔离，请避免交替操作两个版本。

在工程根目录执行。Ubuntu WSL 需有 Docker Engine、Compose v2、curl、Python 3 和 Java 17+。以下示例在 Windows 编译，再在 WSL 中运行。两个版本使用不同端口。

```powershell
mvn package
wsl -d Ubuntu -u root -- systemctl start docker
wsl -d Ubuntu -u root -- bash run.sh
```

[run.sh](run.sh) 会启动容器，等待数据库、Redis 和 Proxy 端口就绪后启动 Java。首次运行自动调用 [infra.sh](infra.sh) 部署中间件。保持这个命令运行可避免只剩 systemd 服务时 WSL 自动退出。手动启动时按 Ctrl+C 可停止前台应用。

MySQL 8 使用 13316，Redis 7 使用 16389，RocketMQ 5.3.2 Proxy 使用 18081。端口只绑定本机。首次执行 infra.sh 会生成本地 .env。默认不删除 volume，MySQL 只在空数据卷中导入 schema.sql 和 data.sql。首启设置明后两天的课程，持久化后不会自动重复开课。停止中间件用 `docker compose stop`，再次启动用 `docker compose start`。执行 Maven clean 后需重新运行 infra.sh 恢复 RocketMQ 分发包。

## 关键实现与取舍

- [预约服务](src/main/java/cn/rally/service/ReservationTransactionService.java) 在 READ COMMITTED 本地事务内先锁课程行，按余量条件扣减，(lesson_id, athlete_id, active) 唯一约束阻止重复预约。取消后 active 置空，允许重新排队。满班时按预约 ID 排队，释放名额时优先转给队首，避免抢占。锁位 5 分钟，截止时间不晚于开课。热点单课的写操作会串行化。
- [异步事件](src/main/java/cn/rally/task/OutboxDispatchTask.java) 把事件与预约写入同一事务，发送成功后删除事件。rally-expire 为延迟主题，消费时按真实 deadline 判断是否释放。[定时扫描](src/main/java/cn/rally/task/InventoryRecoveryTask.java) 每 5 秒兜底。两条路径复用同一状态检查。投递失败保留事件，下轮重试，尚无死信隔离。
- [场馆缓存](src/main/java/cn/rally/component/cache/VenueCache.java)与[限流](src/main/java/cn/rally/component/RedisRateLimiter.java) 通过 Redisson 锁与二次检查重建场馆目录，TTL 240–359 秒，使用 Redis GEO 获取附近距离。浏览器对无距离的场馆用球面距离计算。默认人民广场，支持手动切换出发点。Lua 固定窗口每用户每秒最多 5 次抢位，SQL 保存签到，Redis 按日维护 Bitmap。
- [运动圈](src/main/java/cn/rally/repository/FeedRepository.java) 用自增 ID 游标翻页。关注页用 ZSet 缓存首屏 ID，发布后经普通主题分批失效粉丝缓存，30 秒 TTL 兜底。点赞与关注由关系表主键去重。
- 本地身份 Cookie 有效期 7 天。仅面向本机测试，Redis 与 MQ 未配置公网访问和生产认证。前端静态图片来自 Unsplash，使用固定演示图集。

## 测试

在项目根目录执行 `node benchmark/frontend.mjs` 可离线测试五个页面的 HTML 生成、预约状态和文本转义，无需浏览器。该测试不覆盖 CSS 布局。

参见 [测试代码](src/test/java/cn/rally/RallyTest.java)、[JMeter 计划](benchmark/rally.jmx) 和 [实测记录](benchmark/REPORT.md)。

## 排课与候补

- 在「团课抢位」选择日期、休息时间和转场方式。步行、骑行、乘车按 5、15、25 km/h 估算，Haversine 球面直线距离除以速度后向上取整到分钟，同馆为 0。仅用于推荐，未接入导航或路况，首次出发时间由用户安排。
- 排除满员、已选和无法与已有预约或候补衔接的课程。按结束时间排序，每个场馆维护前缀最优解。针对每个出发场馆，用开课时间减去转场与休息时间，二分查找可衔接的最优前驱。优先新增训练分钟数，其次减少新增课程之间的估算转场时间，再减少节数。候选数 n、场馆数 V 时，推荐核心耗时 O(n V log n)，额外空间 O(n)，不含候选筛选。运行 `node benchmark/routes.mjs` 可与穷举结果比较。
- 同一用户并发抢不同课程时，事务先锁课程再锁用户，按左闭右开区间检查冲突。锁位、候补、确认均占用时段，前一节下课时间等于后一节开课时间时允许预约。
- 候补转为锁位后，事务提交事件通过 SSE 发出刷新提示。客户端按当前会话读取预约，仍需在截止时间前手动确认。cluster 模式通过 Redisson RTopic 广播用户 ID，各节点只向本地匹配的连接发送刷新信号。Redis Pub/Sub 不保存离线消息，连接恢复时重新拉取状态，前台有未确认记录时每 15 秒补查一次，锁位截止后每 2 秒检查释放状态。
- 前端回归运行 `node benchmark/frontend.mjs`。在单独终端运行 `java -jar target/rally-1.0.0.jar --server.port=18764` 启动一次性内存库，启动完成后依次运行 `python benchmark/updates.py` 和 `python benchmark/overlap.py`。这两个脚本会创建体验用户并写入预约，只用于独立演示库。

## 库存对账与多实例测试

每 60 秒扫描课程，按容量减去有效 HELD、CONFIRMED 数量计算余量。过期锁位在释放事务完成前仍计入占用。候补不消耗席位。发现偏差时逐课加锁、重新统计并修正，按候补顺序补位。多节点同时执行时后来的事务重新读取已提交结果。实际占用超过容量时记录错误，不删除预约。生产规模扩大后需要关注全表聚合的代价。

在 Ubuntu 项目根目录准备好 .env、RocketMQ 二进制和新版 jar 后，用 `bash benchmark/dual-infra.sh` 创建独立的 rallydual 测试环境。运行 `bash benchmark/dual-run.sh` 启动 18765、18766 两个实例。等两个节点就绪后，在另一个终端运行 `python3 benchmark/dual.py`。脚本只向专用测试环境写入数据，停止两个测试进程后可运行 `bash benchmark/dual-infra.sh down` 移除测试容器与测试卷。详见 [压测报告](benchmark/REPORT.md)。


## 热门课程的并发预约

单节点内按课程编号组织等待队列。空闲时立刻执行首个请求，不设置等待窗口。上一批事务执行期间到达的请求，按入队顺序每批默认最多合并 64 个。由这一批的首个请求线程执行数据库事务，其他请求等待提交结果。跨节点顺序由课程行锁的获取顺序决定，候补递补沿用数据库预约编号顺序。

每批先锁课程，再按用户 ID 排序锁用户，批量查重和查时间冲突。按剩余量与实际空位的较小值分配名额，已有候补时不允许新请求插队。批量扣减并写入预约，同一课程同批锁位共用到期时间和一条回收任务。发生数据库异常时整批回滚，冲突用户单独返回 409。请求未提交前不会返回成功，进程内排队没有持久化，连接中断时可查询预约或幂等重试。

对比压测沿用双节点测试环境。先保留旧版 jar，依次使用 `bash benchmark/dual-run.sh target/pre-reserve.jar` 和 `bash benchmark/dual-run.sh` 启动对应版本，两次之间先停旧节点。每次两个节点就绪后分别运行 `python3 benchmark/dual.py --label before` 和 `python3 benchmark/dual.py --label after`。执行 `python3 benchmark/compare.py` 汇总正式样本，`python3 benchmark/overlap.py --dual` 在两个节点上测试同一用户同时抢时间重叠的课程。只在独立测试环境运行。
