# 码问社区

一个基于 Spring Boot 的问答社区，支持发帖、多级评论、站内通知、热门标签排行与发帖限流。

> **项目定位**：本项目基于开源项目 [codedrinker/community](https://github.com/codedrinker/community) 做二次开发与架构改造，不是从零自研。原始版本是 2019 年的 Spring Boot 2.1 + Thymeleaf 服务端渲染架构，我的工作集中在数据层迁移、认证改造、并发问题修复和工程化补齐，具体见「改造记录」一节。

---

## 技术栈

| 分层 | 选型 |
|---|---|
| Web 框架 | Spring Boot 2.1.4 |
| 持久层 | MyBatis 3.5.1 + HikariCP |
| 数据库 | MySQL 8.0，Flyway 管理 19 个版本迁移 |
| 模板引擎 | Thymeleaf 3（服务端渲染，未做前后端分离） |
| 认证 | JWT（HS256）存放于 Cookie |
| 本地缓存 | Guava Cache |
| 构建 | Maven，`dev`（H2）/ `mysql` 双 profile |

---

## 快速开始

### 1. 建库

```sql
CREATE DATABASE community DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
```

### 2. 配置数据库连接

修改 `pom.xml` 中 `mysql` profile 的四项：

```xml
<db.url>jdbc:mysql://127.0.0.1:3306/</db.url>
<db.user>你的账号</db.user>
<db.password>你的密码</db.password>
<db.driver>com.mysql.cj.jdbc.Driver</db.driver>
```

### 3. 执行迁移

```bash
mvn -Pmysql flyway:migrate
```

会依次执行 19 个迁移脚本，建 7 张表并写入开发用种子数据。

### 4. 启动

```bash
mvn -Pmysql spring-boot:run
```

浏览器打开 `http://localhost:8887`。

### 打包运行

```bash
mvn -Pmysql clean package -DskipTests
java -jar target/community-0.0.1-SNAPSHOT.jar
```

---

## 数据模型

7 张业务表：

| 表 | 作用 |
|---|---|
| `user` | 用户，`account_id` 为第三方平台唯一标识 |
| `question` | 问题，含 `view_count` / `comment_count` / `like_count` / `sticky` |
| `comment` | 评论，`type=1` 回复问题、`type=2` 回复评论，`parent_id` 指向父级 |
| `notification` | 站内通知，`outer_id` 指向被回复的问题或评论 |
| `nav` | 首页导航项 |
| `ad` | 广告位配置 |

关键关联：

```
user 1 ──── N question        (question.creator)
user 1 ──── N comment         (comment.commentator)
question 1 ─ N comment        (comment.parent_id + type=1)
comment 1 ── N comment        (comment.parent_id + type=2，二级评论)
```

评论用**单表自关联**实现多级回复，而不是给每级建一张表：楼层深度靠 `type` 区分，渲染时按 `parent_id` 聚合。代价是查一棵评论树要两次查询（父级 + 子级），收益是表结构稳定、加层级不用改表。

---

## 核心实现

### 1. 认证：JWT 替代「UUID 存库」

原方案登录时生成随机 UUID 存进 `user.token`，每次请求都执行一次 `select ... where token = ?` 验证身份。

改成 JWT（HS256）后：

| | UUID 存库 | JWT |
|---|---|---|
| 验证方式 | 查库比对 | 验签，**不查库** |
| 服务端状态 | 有状态（token 表） | 无状态 |
| 主动失效 | 删库里的 token | 做不到，需加黑名单 |
| 多实例部署 | 需要共享存储 | 天然支持 |

**这是一次取舍，不是升级**：JWT 换来无状态，代价是无法主动踢人。用户改密码或管理员封号时，旧 token 在过期前依然有效，只能靠黑名单补救——那又有状态了。

另一个细节：原表 `token varchar(36)` 刚好够存 UUID，装不下 JWT（通常 200+ 字符）。这个字段长度本身就说明 JWT 的设计前提是**不该被存储**。

### 2. 热门标签：小顶堆 TopN

定时任务每 3 小时扫一遍问题表，统计每个标签的热度（出现一次 +5，再加该问题的评论数），用大小为 10 的**小顶堆**取 Top10。

复杂度从全排序的 `O(n log n)` 降到 `O(n log k)`，k=10。

### 3. 发帖限流：固定窗口 + 事件解耦

用户 1 分钟内最多发 2 帖，第 3 次起拦截。计数存在 Guava Cache（`expireAfterWrite(1, MINUTES)`），超限发布 Spring 事件，监听器累计违规次数，达到阈值禁用账号。

**固定窗口的已知缺陷**：窗口边界处可能放过接近 2 倍的请求（比如 12:00:59 发 2 次、12:01:01 再发 2 次）。要严格限制需换滑动窗口（Redis ZSet）或令牌桶。

---

## 改造记录

### 数据层：H2 → MySQL 8

原项目默认跑 H2 文件库，换机器就废。迁移过程中的三个坑：

1. **驱动版本**：`mysql-connector` 5.1.45 不认识 MySQL 8 的 `caching_sha2_password`，报 `Unable to load authentication plugin`。升到 8.0.33 并把驱动类名从 `com.mysql.jdbc.Driver` 换成 `com.mysql.cj.jdbc.Driver`。
2. **Flyway 占位符**：迁移脚本里出现 `${}` 文本，Flyway 默认会当占位符替换，报 `No value provided for placeholder expressions`。配置 `<placeholderReplacement>false</placeholderReplacement>` 关闭。
3. **资源过滤损坏字体**：`<resources>` 的 `filtering=true` 作用于整个资源目录，static 下的 woff2 被当文本重新编码（56,780 → 102,826 字节），页面图标全变方块。改为只过滤 `application*.properties`。

### 分页：RowBounds → 游标

原定时任务用 `RowBounds` 做「分批」，实为**逻辑分页**——SQL 里没有 `LIMIT`，每批把全表查回内存再裁剪。

改成基于主键的游标分页（`where id > #{lastId} order by id limit 20`）后，2 万条数据实测：

| 指标 | RowBounds | 游标分页 |
|---|---|---|
| 单批返回行数 | 20,000 | 20 |
| 单次任务总传输 | 2000 万行 | 2 万行 |
| 耗时 | 576 ms | 484 ms |

耗时只快 16%，因为本机 H2 没有网络开销。真正的问题不是单次慢，而是**传输量随数据量平方增长**——10 万条时旧方案累计传输 5 亿行。

### 限流：修复并发丢计数

并发测试发现 1000 次并发调用下丢失 50 次计数（应拦 998 次，实际 948 次，丢失率 5%）。根因是 `Cache.get` + `put` 分两步非原子，两个线程可能读到同一个旧值。

改用 `ConcurrentMap.merge` 原子累加后计数恢复准确（见 `QuestionRateLimiterTest`）。

同时发现缓存容量设成 10 是个隐患：第 11 个违规用户会挤掉最早那个的计数，而禁用需要累计 60 次——多人违规时风控形同虚设。改为 1000。

---

## 已知问题

- **未做前后端分离**：页面由 Thymeleaf 服务端渲染，接口不是 RESTful，前端无法独立部署。
- **OAuth 登录已停用**：GitHub/Gitee 回调需要公网地址，本地跑不通，密钥已外置到环境变量。当前用 JWT 直接签发 token 做本地调试。
- **头像转存任务已禁用**：原逻辑调 UCloud 图床，属第三方付费服务，本地无密钥。
- **无 CI**：没有 GitHub Actions，测试只在本地跑。
- **无压测数据**：只有定时任务的单点耗时，没有接口级 QPS / P99。
- **凭据仍未完全隔离**：打包时数据库密码会写进 jar，生产环境应改为打包后由环境变量注入。

---

## 开发记录

| 日期 | 内容 |
|---|---|
| 2026-11-04 | 限流并发缺陷修复、JWT 认证改造、RowBounds 改游标分页 |
| 2026-11-23 | H2 迁移 MySQL 8、驱动升级、资源过滤修复、种子数据、jar 打包 |
