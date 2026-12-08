# 赶海钳 Bedrock 模型

双手分别握住橙色防滑握柄，推动交叉钳臂夹住海岸生物。工具宽面采用浅金色，铰轴和柄箍采用深棕色。金属面上的三个深点是贴图细节。

![赶海钳三分之四视图](../../../../preview/sea_tongs_three_quarter.png)
![赶海钳物品图标](../../../../textures/items/sea_tongs_icon.png)

## 模型与贴图

- [赶海钳 Blockbench 工程](sea_tongs.bbmodel)和 [Bedrock 几何](sea_tongs.geo.json)包含 13 个立方体、3 个骨骼，约 156 个三角面。钳子全长约 15.4 个模型单位，预览中的原版玩家高 32 个模型单位。
- [赶海钳贴图](../../../../textures/items/sea_tongs_texture.png)为单张 64×64 不透明材质的颜色图集。由 BWIKI 公开物品图标取样，例如钳面 `#FFE79E`、高光 `#FFF7CE`、橙握柄 `#EFBD5A`、握柄深纹 `#B46421` 和铰轴 `#5A4A2A`。3D UV 和新物品图标由项目生成。[BWIKI 图标参考](https://patchwiki.biligame.com/images/xbgd/4/42/leaubprr4s58sq2jk9am51r35cvvamk.png)
- 两侧钳口骨骼共用铰点 `[0, 3.1, 0]`，绕 Z 轴做反向旋转。每条钳臂跨过铰点连接对侧握柄，闭钳时两只手随握柄一起收拢。
- 钳尖中央新增 `catch_grip` 挂点。游戏端可将捕获目标的展示模型对准该点，随赶海钳一起抬升。

## 原版玩家动作

玩家动作使用原版 Bedrock `rightArm`、`leftArm`、`rightItem` 等骨骼。每条手臂以肩为枢轴整体转动。Classic 和 Slim 按各自的手臂宽度校准握持距离。第三人称还运用 `waist`、`head` 和原版双腿表现潜行和受撞。第一人称使用单独的手臂与持物轨道。骨骼层级及枢轴采用 `geometry.humanoid.custom`。[Mojang Bedrock Samples](https://github.com/Mojang/bedrock-samples/blob/main/resource_pack/models/entity/humanoid.custom.geo.json)

| 片段 | 触发或用途 | 原型时间 | 工具动画 |
|---|---|---|---|
| `held_idle` | 双手把合拢的钳子斜抱在胸前 | 循环 | 闭钳静态 |
| `ready` | 按下左键，双手把钳子伸向前下方并张开钳口 | 0.18 秒 | `ready` |
| `aim_idle` | 按住左键，固定双臂和钳口姿势，站定与移动共用 | 持续到松手 | `aim_idle` |
| `sneak` | 按住左键时慢走，第三人称只叠加双腿迈步 | 0.92 秒一步态周期 | 沿用 `aim_idle` |
| `catch_release` | 松开左键后前探闭钳。空夹则收回，命中则接获取动画 | 0.19 秒闭钳，0.33 秒进入获取，空夹总长 0.82 秒 | `catch_release` |
| `catch_obtain` | 双手举钳展示夹到的生物，螃蟹随钳口放低并缩小，双手回到待机 | 总长 1.48 秒，片段内 0.78–1.18 秒缓入缓出缩到零 | `catch_obtain` |
| `hit_held` | 待机时受撞，踉跄后恢复双手持钳 | 1.00 秒表现时长 | 闭钳静态 |
| `hit_recover` | 待夹时受撞，左手短暂松开，钳口收拢后恢复双手持钳 | 1.00 秒表现时长 | `hit_recover` |

输入状态机以秒为单位。按住时返回 `movementScale = 0.35`，松开后闭钳时返回一次 `capture`。`resolveCapture` 是游戏接入端在闭钳帧调用的同步回调，返回已成功领取目标的展示数据或 `null`。成功时用 `displayTarget` 驱动钳尖展示，用 `displayScale` 设置挂件缩放。其中 `displayScale` 已乘以个体原始比例。缩到零或卸下工具时清空展示。捕获入包、图鉴更新和世界实体处理由游戏端在同一次捕获判定中完成。 [输入状态机](sea_tongs_control.mjs) · [录像观察与原型参数](../../../../12-赶海动作机制.md)

## 预览与导出

- 视频左侧是第三人称，右侧是第一人称。演示长按慢走后夹住目标、举起展示和收回。关键帧图依次展示待机、待夹、慢走、闭钳、举钳和回到待机。联动工程里的壳状模型用于预览，实际展示模型由 `displayTarget` 决定。 [Steve](../../../../preview/sea_tongs_vanilla_steve.mp4) · [Alex](../../../../preview/sea_tongs_vanilla_alex.mp4) · [关键帧](../../../../preview/sea_tongs_vanilla_cases.png)
- 联动工程可在 Animate 中逐帧检查。[Steve 第三人称](../../../../preview/shore_player_tongs_steve_third.bbmodel) · [Steve 第一人称](../../../../preview/shore_player_tongs_steve_first.bbmodel) · [Alex 第三人称](../../../../preview/shore_player_tongs_alex_third.bbmodel) · [Alex 第一人称](../../../../preview/shore_player_tongs_alex_first.bbmodel)
- 玩家动画 JSON 每种体型包含第三人称八段、第一人称七段。第一人称移动直接沿用待夹片段。 [Steve 动画](../../player/shore_player_steve.animation.json) · [Alex 动画](../../player/shore_player_alex.animation.json) · [钳口动画](sea_tongs.animation.json)
- 游戏接入时需要从目标平台读取左键按下、持续和松开，将移动倍率应用到玩家实际速度，并在 `capture` 时做服务端命中判定。Bedrock 还需配置 attachable 和动画控制器，持钳时让双臂轨道优先于原版摆臂，第三人称同时叠加腿部轨道。第一人称预览使用本地相机。游戏里的相机、皮肤和副手组合待客户端验证。
