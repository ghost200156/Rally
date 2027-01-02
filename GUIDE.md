# 跃场运行指南

## 本地演示

使用 Java 17+、Maven 3.9。在仓库根目录执行以下命令。

    mvn package
    java -jar target/rally-1.0.0.jar

打开 http://127.0.0.1:18761/ 。默认使用 H2 内存库，重启后恢复示例数据。选择「全身力量循环」下单，再进入「我的订单」模拟支付或取消。仅展示有效订单。演示金额为 39 元，无真实收款、退款及第三方支付功能。

## 完整模式

在 Windows 构建，在 Ubuntu WSL 准备 Java 17+、Docker Engine 和 Compose v2。

    mvn package
    wsl -d Ubuntu -u root -- bash infra.sh
    wsl -d Ubuntu -u root -- bash run.sh

服务入口 http://127.0.0.1:18763/ 。MySQL、Redis、Kafka 分别使用本地端口 13316、16389、19092。首次运行生成 .env。示例课程仅在首次初始化时设置日期，持久化环境中过期的课程不会自动重排。开发环境单 Redis、单 Kafka Broker，不适合直接公网部署。

## 从旧预约版升级

先备份 MySQL 和 Redis，停止接单并排空老版本申请、Kafka 消息及 dispatch 到期任务。停掉旧应用后，在原 Compose 工程中保留 .env 和数据卷，执行 bash infra.sh 再启动新版。不可混跑新旧消费者。

迁移脚本将老的已确认记录标记为 PAID（只代表保留原名额），未确认锁位改为 UNPAID 并沿用原截止时间，候补和取消记录改为 CLOSED。旧候补不再递补。旧版压测脚本和 tutorial.md 中的批量预约流程仅适用于历史提交 02e05b7。

## 接口

写操作需要有效会话 Cookie 和 X-Rally: 1 请求头。先 GET /api/home 获取体验身份。

- POST /api/reserve/{lesson} 提交单笔申请。完整模式返回 202 和 requestId。已有订单返回 200，满员或已开课返回 409。
- GET /api/reserve/result/{requestId} 查询本人申请。PENDING 表示尚无结果，BOOKED 表示已有订单，FULL 或 CLOSED 表示未下单。
- GET /api/bookings 查询有效订单和价格。POST /api/bookings/{id}/pay 模拟支付，POST /api/bookings/{id}/cancel 取消未付款订单。已支付订单不提供退款。
- GET /api/venues/{id} 查询场馆详情。管理端更新名称和地址须预先设置环境变量 RALLY_ADMIN_TOKEN，默认禁用。PUT /api/venues/{id} 需附 X-Admin-Token 和 JSON 字段 name、address。

完整模式的 Kafka 主题为 rally-order、rally-close、rally-stock、rally-venue、rally-note。旧消费者和旧主题里的消息不会自动迁移。旧版性能数字不适用于单笔订单架构。
