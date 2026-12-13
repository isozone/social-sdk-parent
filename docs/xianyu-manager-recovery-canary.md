# 闲鱼管理端：单实例二维码事务与发货队列灰度

本地候选，非已部署版本。仅限自有管理端的一次性二维码事务、账号状态与可证实未提交任务的暂停保护。**不提供网页版“保持”自动选择，不承诺平台登录时长。** 0.0.7 的 XianyuLoginApiService 和 XianyuApiFacade 只提供创建、按 sessionId 轮询、等待、取消；现有 API 没有同一官方网页文档和授权回执的绑定。管理页的图片及随机代次都不能作为官网网页授权回执。

## 宿主和配置

* `scripts/docker/Dockerfile` 以 Java 17 打包 Spring Boot，manager POM 在正常构建中将 Vue 构建产物放入 static。浏览器访问 `/#/app/accounts`，请求同源 `/api`。根目录 Compose 的端口是 8080:8080；`scripts/docker/docker-compose.yml` 默认 APP_PORT=8080，容器内 8080。不代表任何已运行环境的真实代理端口。仅可在可信 HTTPS 反代或本机回环下使用管理端的随机代次；代理需保留 Authorization、X-Sdk-Dialog-Generation、POST/GET/DELETE，禁缓存，勿记录请求正文或身份材料。
* 仅支持一个服务进程，事务和授权记忆不跨进程。不能把同一账号交给多个版本或共享同库的多个调度器。默认两个入口均未启用；本地测试可在**独立隔离环境**设置以下非秘密配置，不直接套用到正式账号：
  ```yaml
  xianyu:
    manager:
      owned-qr: true
      recovery-accounts: "51" # 仅示例本地内部主键；逗号分隔，最多20个
  ```
  优先用独立外部 YAML 配置；生产需经过单独授权、预演与回退评审。不得把账号名称、平台 ID、密码或其它秘密填入 recovery-accounts。未配置名单不启用发货保护，名单与 owned-qr 不匹配时拒绝启动。owned-qr 影响整个管理端二维码入口，不是后台所有登录方式的总开关。原账号重授权要求仍有效的超级管理员、原目标账号和原平台主体匹配。不要在未核实提供方权限的环境中放开真实扫码。
* 默认 SQLite 应用采用原始表结构。要求 virtual_ship_task.order_id 已是唯一键、状态列容纳 AUTH_WAIT，且订单、配置、发货日志、终态、卡券关联表均存在。无新增表或迁移。SQLite 临时空库读项目原表建表语句通过，MySQL/PostgreSQL 尚未做本轮集成验证。先在隔离库评估表结构、时区和执行计划。不要为了验证迁移去修改在线库。

## 状态、恢复和退出

1. 正常身份认证来自 Spring Security；本轮面板 GET /api/accounts/recovery/status 只为名单内的账号向超级管理员展示数量。网络短时异常暂停，明确失效需原账号重验；冻结、停用不能由重试清除。原账号的成功重验只在本进程内登记当前账号和登录版本，不会直接触发发货。重启、换号、登录版本变更均需重新验证。
2. 仅在 canonical 的本地订单创建新任务时标记 AUTH_WAIT。旧 PENDING、已处理/已失败、证据不明及已占用卡券的任务不回填为未提交。未达到支付、卖方、订单、商品、配置与无历史发货证据等条件时不认领；buyer_to_confirm 不能单靠旧 PAID 映射放行。定时调度仍按原执行时间进行，条件更新先使 AUTH_WAIT → PROCESSING，只有一位认领者能进入原业务规则。已确认、待回执、处理中、超时或可能存在外部副作用的任务不自动重放。进程在认领后异常退出时保留现场交人工核对，不保证外部系统 exactly-once。复核前不要人工改写任务标记或清空消息字段。
3. 安全范围是管理端扫码、订单/商品调度状态检查与名单内的虚拟发货主链/补发任务，不是所有业务或所有登录方式。原服务的其他定时器不会因此被总停。通过受控角色和服务配置另行禁用任何未授权的发送、订单、登录或其它外部副作用。本地验收实例不注册这些调度器。
4. 回退前必须先停止相关账号的自动发货、补发和人工重试，保留原配置、镜像和已有备份，逐笔核对 AUTH_WAIT、PROCESSING、SENT_PENDING_ACK 与 FAILED 等状态；旧版本不识别 AUTH_WAIT，且可能重试 FAILED 或待回执任务。**不得简单移除名单、热切换到旧版本后就重新开放重试**。不得清空或批量重标状态。确认无歧义、没有在途批次后再按正常授权运维流程切回。

## 可重复本地验收

项目根目录，依赖已缓存、前端安装完整、JDK 21（编译目标 17）、Node 和 Chrome。仅限测试专用的空库、合成身份和模拟平台；不会启用真实业务。非 macOS 用 -Dsdk.browser.path 指定本机 Chrome 可执行程序。Chrome 以隔离临时目录访问随机回环地址，不依赖现有浏览器。

```sh
mvn -o -pl social-sdk-xianyu-manager -am -Dskip.frontend=true -DskipTests=false \
  -Dsurefire.failIfNoSpecifiedTests=false -Dsdk.owned.browser=true \
  -Dtest=DeliveryRecoveryTest,AccountPausePolicyTest,OwnedQrAttemptsTest,AutoShipNotifyLoopTest test
node social-sdk-xianyu-manager-web/tests/account-dialog-state.cjs
```

浏览器用例验证真实 Vue 路由、Spring Security 过滤器、临时 SQLite、单次认领及登录撤销；供应方和身份凭证校验用测试替身，不证明官方真实登录、跨日时长和消息投递。常规服务器包必须重新构建前后端，不能把本地 target 中旧包、浏览器测试脚本、临时配置或测试用户资料当交付制品。
