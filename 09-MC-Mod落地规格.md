# Minecraft Mod 落地规格

## 1. 目标

目标为 Minecraft Java Edition `1.21.1`、NeoForge `21.1.x`、Java `21`。本文件定义模块边界与开发顺序。

## 2. 模块拆分

| 模块 | 主要职责 | 依赖 |
|---|---|---|
| `planet_core` | 成长阶段、玩家/家园存档、事件总线 | 无 |
| `journal` | 图鉴、研究和发现记录 | `planet_core` |
| `cultivation` | 作物、花卉、地块状态、育种 | `planet_core` |
| `ecology` | 生物定义、栖息条件、采集事件 | `journal` |
| `crafting_life` | 食谱、料理效果、订单与商店 | `cultivation`, `ecology` |
| `neighbors` | NPC 档案、关系、日程、委托 | `planet_core` |
| `construction` | 家具、交互、蓝图和权限 | `planet_core` |
| `star_isles` | 星屿内容、旅行点、远征记录 | `journal`, `planet_core` |
| `community` | 访问、交换和分享，可选 | `construction` |

首版不必按这些名字拆成独立 Gradle 子工程；它们首先是代码所有权边界。

## 3. 共享数据模型

建议使用稳定 ID 与数据驱动定义：

```text
PlanetProgress
  schemaVersion
  stageId
  unlockedFeatures[]
  completedGoals[]
  researchPoints

DiscoveryRecord
  entryId
  firstFoundAt
  firstFoundLocation
  submitted
  variants[]

CropPlotState
  cropId
  growthStage
  moisture
  soilType
  plantedAt
  mutationFlags[]

NeighborRelationship
  playerId
  neighborId
  affinity
  lastInteractionDay
  completedEvents[]

ExpeditionRecord
  islandId
  visitCount
  discoveredEntries[]
  milestones[]
```

不要把显示名称作为存档键。所有内容使用命名空间 ID，并为存档结构保留迁移入口。

## 4. 事件契约

系统间通过事件通信，减少直接互相引用：

- `FirstDiscoveryEvent`
- `ResearchSubmittedEvent`
- `CropHarvestedEvent`
- `RecipeCraftedEvent`
- `OrderCompletedEvent`
- `NeighborAffinityChangedEvent`
- `PlanetStageAdvancedEvent`
- `IslandMilestoneReachedEvent`

事件只传稳定 ID 和必要上下文。客户端显示提示，服务端判断奖励和进度。

## 5. 开发里程碑

### M0：项目边界

- 以 Minecraft `1.21.1` 和 NeoForge `21.1.x` 建立开发工程。
- 建立命名空间、配置文件、存档方案和本地化规范。
- 定义原创资源风格，不直接复用原作素材。

### M1：闭环原型

- 一个家园成长核心。
- 两到三种作物。
- 一种生态采集方式。
- 一本图鉴或研究界面。
- 一个料理或订单出口。
- 一个升级目标。

验收目标：玩家能完成“采集/种植 -> 记录/制作 -> 推进成长”的一轮闭环。

### M2：日常生活

- 完整基础种植与多种采集。
- 食谱、订单、货币与商店。
- 家具和基本家园装饰。
- 配置、JEI/REI 等配方兼容按目标环境决定。

### M3：角色关系

- 友邻 NPC、偏好礼物、委托和关系进度。
- 拜访/入住/协助的最小实现。
- 对话和提示本地化。

### M4：星屿探索

- 新区域或维度。
- 独特生态和旅行记录。
- 返回奖励接入研究与成长。

### M5：多人和内容扩展

- 服务器存档同步、访问权限和交易验证。
- 蓝图分享、安全验证和性能测试。
- 增加物种、作物、角色与星屿数据包。

## 6. 配置与数据包

至少开放以下配置：

- 作物成长速度、湿度衰减和枯萎规则。
- 季节/天气限制。
- 物种刷新周期、稀有率和上限。
- 成长需求与奖励。
- 关系收益和每日软上限。
- 商店轮换与订单刷新。
- 星屿入口和旅行限制。
- 多人权限默认值。

配置需校验非法 ID、负数概率和缺失奖励，并在日志中给出可操作的错误提示。

## 7. 存档与兼容

- 所有奖励和进度由服务端计算。
- 对存档使用 schema version 并提供升级迁移。
- 已解锁配方不能因配置热更而无声丢失。
- 维度卸载或服务器崩溃时保持远征和订单状态一致。
- 对常见地图、权限和季节模组预留兼容点，但不在首版强制依赖。

## 8. 可观测性

调试模式可以记录：

- 玩家成长阶段变化及原因。
- 生物生成失败的条件。
- 作物状态转移和变异判定。
- 订单候选生成与价格来源。
- NPC 日程与事件条件。
- 蓝图拒绝的方块或权限原因。

日志默认关闭详细输出，避免污染普通玩家日志。

## 9. 首版范围建议

首版集中交付一个小而完整的体验：家园成长核心、种植、一个采集玩法、图鉴研究、料理/订单、基础装饰。先验证系统之间的供需关系，再扩展角色和星屿内容。

## 10. 开发前待确认

- NeoForge `21.1.x` 的具体补丁版本，以及 Bedrock 格式资产在 Java 端的渲染方案。
- 模组独立运行还是整合现有项目。
- 是否需要多人服务器支持。
- 目标是完整玩法复刻方向，还是原创灵感改编。
- 是否采用季节、任务、地图或经济类外部依赖。
