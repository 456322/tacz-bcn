# TaCZ BCn

[下载 1.0.1](https://github.com/456322/tacz-bcn/releases/tag/v1.0.1) · Fabric / Forge / NeoForge · 仅客户端

装上大枪包后，还没拿出枪，显存就多占了 1 GiB。我们在 Halo 枪包里找到了一个原因。TaCZ 单独加载工作台等方块的贴图，Minecraft 又把它们拼进了方块图集。光是这张图集，连同缩小后的各级贴图就有 1,364 MiB。

TaCZ BCn 让这些独立贴图不再重复进入图集。在同一套客户端上，方块图集缩到了 5.33 MiB。拿枪时用到的贴图也有独立的显存预算。换过一圈枪之后，用不到的贴图会陆续释放。枪包里的 PNG 和模型文件保持原样。

## 1.0.1 兼容性更新

- **Fabric 1.20.1 和 1.21.1** 都能搭配 [TaCZ: Refabricated](https://github.com/Sh1roCu/TACZ-Refabricated) 使用。两个版本都支持贴图流送、压缩、模型回收和精简无效面。
- **LR Tactical 0.4.4** 的近战武器、投掷物、消耗品、闪光盾和工作台也能按需回收贴图。Forge 和 NeoForge 均已实测。
- **Forge 1.20.1** 修复了 Gunsmith Lib 变体在模型回收后丢失主枪引用的问题。切回变体时，它还能和主枪共享模型及动画。
- **NeoForge 1.21.1** 在 Iris 1.8.12 和 Complementary Unbound 下复测了法线、高光与底图的绑定、回收和恢复。[查看测试记录](docs/verification.md)

## 1.0.0

1.21.1 NeoForge 和 1.20.1 Forge 都可以搭配快速渲染与 Mesh Loader。大贴图在后台解码，分帧上传。用不到的贴图和模型会自动回收。枪包作者可以保留原图，玩家可以按显卡容量调整预算。

把同一把 VK78 的底图从 1K 换到 4K，单次绘制的 GPU 耗时中位数从 0.155 毫秒变成了 0.158 毫秒。更明显的差别在显存上。一张 4K 底图用 RGBA8 要 64 MiB，用 BC7 只要 16 MiB。测试用的是 RTX 4070 Laptop，开启快速渲染、关闭光影。[查看三次测试的完整数据](docs/verification.md)

枪包作者只给一个方块画了一个面，TaCZ 过去仍会为另外五个面创建占位对象。现在模型烘焙时会先算出哪些面有效，只为这些面分配空间。即使贴图还在上传，快速渲染也只会收到这个面的 4 个顶点。

在 Forge 上预热默认包和 Halo 的 188 个枪械外观后，面对象从 700,086 个降到 372,676 个。仅面、顶点和相关数组就少占了 **48.47 MiB Java 堆内存**。NeoForge 上另测了六把 Halo 枪，开关前后同一视角的画面逐像素一致。[查看测试数据](docs/verification.md)

零厚度薄片会保留有面积的正反面，取单点颜色的 UV 也能照常使用。模型仍按每个有效面 4 个顶点绘制，保留各面的 UV 和法线。若附属模组依赖固定六个面的数组，可关闭 `compactCubeFaces` 并按 F3+T 重载资源。

## 0.9.0 的贴图流送与快速渲染

1.21.1 NeoForge 和 1.20.1 Forge 都支持 Accelerated Rendering 1.0.18-alpha。启用透明面剔除时，后台线程会在大图上传前生成透明度位图。等完整贴图上传成功，快速渲染就可以直接用它剔除不可见的面。缓存未命中时仍会读回显卡里的贴图。

- **宽和高都不超过 64 像素**的独立贴图交给原版管理，不占流送预算，也不会被本模组定时回收。65 × 64 仍参与流送。
- 大图分帧写入映射缓冲，整张上传完成前保留旧图或预览。同一帧最多提交一张后台准备好的完整贴图。
- 注册枪包时，模组跳过无关的 JSON 字段。较大的索引分两批并行读取，同一模型的多个皮肤可以复用 UV 统计。重新扫描未改动的 ZIP 枪包时，TaCZ 可复用上次校验通过的描述信息。
- 无光影实测中，完整 mip 链没有带来稳定的加速。4K BC7 的单张显存占用从 16 MiB 增到 21.33 MiB，因此本版继续只上传第 0 级。[查看实测方法和数据](docs/verification.md)

## 0.8.0 的内存优化

同一把枪换了皮肤，枪身的形状往往没变。现在同一份模型里的相同几何只留一份，骨骼、动画、配件显隐和贴图仍然各用各的。把默认包和 Halo 的 188 个枪械外观全部预热后，Java 堆少用了约 **254 MiB**。只用一两个外观时，节省量也会小得多。

开启 TaCZ 的懒加载后，枪械模型闲置 **5 分钟**会陆续回收。TaCZ 定期预热的背包物品和正在绘制的模型会继续保留。再次使用时由 TaCZ 重建，第一次切回复杂模型可能有短暂等待。贴图和模型各自计时，512 MiB 的贴图显存预算不限制 Java 堆。

在 Forge 的 Accelerated Rendering 1.0.18-alpha 上，透明面剔除只需记录每个像素是否完全透明。四张 4K 图的常驻缓存从 **256 MiB 降到约 8 MiB**。0.8.0 首次读回仍需要临时图像。[查看测试条件和适用范围](docs/verification.md)

## 安装

按客户端版本和加载器选一个文件，和对应的 TaCZ 一起放进 `mods`。升级时移出旧版，再重启游戏。服务器无需安装。

| Minecraft | 加载器 | 1.0.1 文件 | 实测 TaCZ |
| --- | --- | --- | --- |
| 1.21.1 | NeoForge 21.1.x | [tacz-bcn-neoforge-1.21.1-1.0.1.jar](https://github.com/456322/tacz-bcn/releases/download/v1.0.1/tacz-bcn-neoforge-1.21.1-1.0.1.jar) | [1.2.0-hotfix2](https://modrinth.com/mod/timeless-and-classics-zero/version/ynVt8gti) |
| 1.20.1 | Forge 47.x | [tacz-bcn-forge-1.20.1-1.0.1.jar](https://github.com/456322/tacz-bcn/releases/download/v1.0.1/tacz-bcn-forge-1.20.1-1.0.1.jar) | 1.1.8-hotfix2、1.2.0-hotfix2 |
| 1.21.1 | Fabric Loader ≥ 0.19.2 | [tacz-bcn-fabric-1.21.1-1.0.1.jar](https://github.com/456322/tacz-bcn/releases/download/v1.0.1/tacz-bcn-fabric-1.21.1-1.0.1.jar) | [Refabricated 1.0.2](https://modrinth.com/mod/tacz-refabricated/version/ifLMGCZo) |
| 1.20.1 | Fabric Loader ≥ 0.17.2 | [tacz-bcn-fabric-1.20.1-1.0.1.jar](https://github.com/456322/tacz-bcn/releases/download/v1.0.1/tacz-bcn-fabric-1.20.1-1.0.1.jar) | [Refabricated 1.0.2](https://modrinth.com/mod/tacz-refabricated/version/LlLnMHGP) |

Fabric 需要对应 Minecraft 版本的 [Fabric API](https://modrinth.com/mod/fabric-api)、[Forge Config API Port](https://modrinth.com/mod/forge-config-api-port) 和上表中的 Refabricated。只装一份 TaCZ。Fabric 版暂未启用快速渲染的透明度位图优化。Fabric 1.21.1 另用 Iris 1.8.8 和 Sodium 0.6.13 进世界检视了六把枪。

### LR Tactical 战术装备

[LR Tactical](https://github.com/LesRaisins-Studios/LesRaisins-Tactical-Equipements) 0.4.4 的 21 张模型底图最大为 512 × 512，默认全部保留原色。14 张参与流送和闲置回收，另外 7 张 64 × 64 小图由原版管理。物品栏图标不计入装备贴图预算。

[Forge 1.20.1 版](https://modrinth.com/mod/lr-tactical/version/6R4xXztr) 和 [NeoForge 1.21.1 版](https://modrinth.com/mod/lr-tactical/version/8PKufdk5) 均搭配 TaCZ 1.2.0-hotfix2 实测。**LR Tactical 0.4.4 要求 NeoForge 21.1.233 或更新版本**。使用旧版 NeoForge 的玩家如果只装 BCn，可以继续使用原来的加载器。

枪包作者可以在 `display/melee`、`display/throwable` 或 `display/consumable` 的展示文件里指定 `model` 和 `texture`。贴图可跨命名空间，使用高清底图时沿用枪械的压缩门槛及像素风保护。无须安装 Mesh Loader。

### Gunsmith Lib 变体

Gunsmith Lib 可选。Forge 1.20.1 上，TaCZ 1.1.8-hotfix2 搭配 [Gunsmith Lib 6.4.5](https://www.curseforge.com/minecraft/mc-mods/gunsmith-lib/files/9100234)，TaCZ 1.2.0-hotfix2 搭配 [Gunsmith Lib 7.4.0](https://www.curseforge.com/minecraft/mc-mods/gunsmith-lib/files/10586264)。装好后自动生效。模型回收仍需开启 TaCZ 的懒加载。如果其他版本缺少变体重绑接口，BCn 会停用闲置模型回收，贴图流送继续运行。

### TaCZ Charms 挂件

符合流送条件的 TaCZ Charms 挂件和枪械共用同一份显存预算。Charms 1.1.1 自带 19 张底图，最大 256 × 256，全部保留原色。它们加起来约 1.25 MiB。0.9.0 保留其中 7 张 64 × 64 小图，另外 12 张闲置后可以回收。换上高清挂件包时，模组会按实际模型的 UV 判断是否适合压缩。

挂件包作者可以在 `assets/<命名空间>/tacz_charms/charms/*.json` 中用 `model` 和 `texture` 指定模型与底图。两者可以不同名，也可以来自不同的命名空间。改完资源包按 F3+T 就能刷新对应关系。

**挂件本体也要选对版本。** 1.21.1 需要 NeoForge 版 Charms。Forge 的 `tacz_charms-1.1.1.jar` 可搭配 TaCZ 1.1.8-hotfix2，和 Forge TaCZ 1.2.0-hotfix2 同装时会在挂件自身的 `BedrockPartMixin` 处启动失败。

### 其他模组

NeoForge 21.1.219 实测搭配 [Accelerated Rendering 1.0.18-alpha](https://www.curseforge.com/minecraft/mc-mods/accelerated-rendering/files/10462349)、[Mesh Loader 0.3.0](https://modrinth.com/mod/tacz-mesh-loader/version/br1MuS1v)、[Iris 1.8.12](https://modrinth.com/mod/iris/version/t3ruzodq) 和 [Sodium 0.6.13](https://modrinth.com/mod/sodium/version/Pb3OXVqC)。光影使用 Complementary Unbound r5.8.1 的 labPBR 模式。

| Forge 1.20.1 实测组合 | 说明 |
| --- | --- |
| [TaCZ 1.1.8-hotfix2](https://modrinth.com/mod/timeless-and-classics-zero/version/AzCBJlex) | 如需 Mesh Loader，搭配 [0.1.8](https://modrinth.com/mod/tacz-mesh-loader/version/PGQI9VTN) |
| [TaCZ 1.2.0-hotfix2](https://modrinth.com/mod/timeless-and-classics-zero/version/AZ6eoM0j) | 如需 Mesh Loader，搭配 [0.3.0](https://modrinth.com/mod/tacz-mesh-loader/version/qUJpc38c) |
| [Accelerated Rendering 1.0.18-alpha](https://www.curseforge.com/minecraft/mc-mods/accelerated-rendering/files/10462363) | 检查 BC7 压缩前后的透明像素，避免加速渲染误判可见面 |
| Oculus 1.8.0、Embeddium 0.3.31 | 用 Complementary Unbound r5.8.1 的 labPBR 模式验证，法线和高光保留原图 |

挂件、快速渲染、Mesh Loader 和光影都可选。透明度位图只在上述两款 1.0.18-alpha 发布包上启用。OptiFine 尚未测试。

## 哪些图会被压缩

- **最长边不到 1024 像素**的贴图保留原色。像 AK 的 256 × 256 底图，木护板和金属机匣的颜色就不会因分块压缩混在一起。
- **最长边达到 1024 像素**时，先看模型的每个面在实际贴图上占多少像素。超过 80% 的面各自占用不到 96 个像素，就保留整张底图。Glock 17 的底图虽然有 1024 × 1024 像素，1,569 个面里有 1,458 个小面，占 92.9%。这张图会保留原色。
- 其余符合条件的模型底图和枪械 HUD 优先用 BC7。驱动不支持或压缩结果不满足快速渲染的透明度要求时，依图片类型回退到 BC1、BC3 或原图。法线、高光和自发光贴图不做有损压缩。

无论是否压缩，受管贴图都按需加载。默认预算为 **512 MiB**，可用 `textureBudgetMiB` 调整。预算包括独立模型贴图、战术装备、挂件、枪械 HUD，以及能识别的 Iris 或 Oculus 配套材质。超出预算时先释放最近没用过的贴图。即使没超预算，闲置 **5 分钟**也会释放。正在绘制的贴图可以暂时超过预算。方块图集、瞄具缓冲、光影场景和其他模组的显存另计。

## 一张贴图能省多少

以正方形底图为例，只算最高分辨率一级。RGBA8 每像素 4 字节，BC7 每 4 × 4 像素块 16 字节。像素风保护和设备支持情况会影响实际使用的格式。

| 尺寸 | RGBA8 | BC7 |
| --- | ---: | ---: |
| 1K × 1K | 4 MiB | 1 MiB |
| 2K × 2K | 16 MiB | 4 MiB |
| 4K × 4K | 64 MiB | 16 MiB |

### 如果贴图一直留在显存里

关掉压缩和流式回收，在 TaCZ 1.2.0-hotfix2 的默认枪包中逐张请求贴图并保持加载。323 张模型底图、71 张 HUD 和 228 张图标共占 **118.79 MiB**。再加载 120 张法线和 210 张高光，合计 **245.68 MiB**。

这是让 952 张贴图同时驻留的实测值。正常游戏只按需加载，实际占用取决于你用过的枪、配件和光影设置。方块图集和驱动开销另计。[查看实测记录](docs/verification.md)

## 切枪和重新加载

从 0.6.0 起，默认在后台解码大图、读取模型 UV 并压缩贴图。大图首次出现时可能短暂显示占位色和低分辨率预览。上传分几帧进行，传完才替换当前贴图。小图继续走原来的直接加载路径。

驱动可能让整个游戏等一次大图编码完成。为缩短这种等待，BC7 编码在单独的 OpenGL 上下文中分段进行。渲染线程每帧默认向上传缓冲写入最多 4 MiB，目标用时 1.5 毫秒。单次驱动调用无法中断，偶尔仍会出现长帧。大图的完整数据也需要时间才能就绪。

## 调整设置

Forge 和 NeoForge 的配置文件是 `config/taczbcn-client.toml`，Fabric 使用 `config/taczbcn-client.properties`。三种加载器的选项名称与默认值相同。改完按 F3+T 重载资源。更改图集选项后建议重启客户端。

| 设置 | 默认值 | 作用 |
| --- | ---: | --- |
| `enabled` | `true` | 总开关 |
| `cacheZipMetadata` | `true` | 复用未变更的 ZIP 枪包描述。打包工具会保留文件大小及时间戳时建议关闭并重启 |
| `textureBudgetMiB` | `512` | 独立贴图预算。设为 0 关闭超预算回收 |
| `textureIdleSeconds` | `300` | 贴图及配套光影材质的闲置秒数。设为 0 关闭超时回收 |
| `compactCubeFaces` | `true` | 烘焙时跳过缺失面和面积为零的面，只为有效面分配空间。无需安装快速渲染 |
| `shareGunGeometry` | `true` | 共享同源、逐项一致的模型几何。遇到改写顶点的附属模组时可关闭 |
| `compactAlphaMasks` | `true` | 将快速渲染用到的枪包透明度缓存压成位图。未安装快速渲染时无效 |
| `modelIdleSeconds` | `300` | 枪械模型和动画的闲置秒数。设为 0 关闭回收，需开启 TaCZ 的 `EnableLazyClientAssetLoad` |
| `asyncUploads` | `true` | 大图后台准备、分帧上传。遇到兼容问题可关闭，恢复同步加载 |
| `uploadMiBPerFrame` | `4` | 每帧分批传输的 MiB 上限。调低可减少每帧工作量，完整贴图出现得更晚 |
| `uploadBudgetMicros` | `1500` | 每帧上传的目标用时，单位为微秒。达到后暂停提交下一块 |
| `hostCacheMiB` | `128` | 系统内存中的压缩数据缓存，设为 0 关闭 |
| `maxEvictionsPerFrame` | `4` | 每帧最多回收的独立贴图数 |
| `pixelArtPercent` | `80` | 小面比例超过这个百分数就保留原图。设为 100 关闭像素风保护 |
| `pixelArtFacePixels` | `96` | UV 面积严格小于此值才计为小面 |
| `preferBC7` | `true` | 优先使用 BC7。首次加载大图时有明显停顿可试着关闭 |
| `compressHud` | `true` | 允许压缩大尺寸 HUD。小字出现色块时可关闭 |
| `minPixels` | `16384` | 额外的宽 × 高下限。调低它不会让短于 1K 的图参与压缩 |
| `trimBlockAtlas` | `true` | 跳过自动收集的重复贴图。其他模组动态读取方块图集出现缺图时可关闭 |
| `scopeIdleSeconds` | `15` | 瞄具缓冲单独计时。设为 0 关闭这项回收 |
| `logTextures` | `false` | 在 `logs/latest.log` 记录压缩、像素风判断、回收和恢复 |

从旧版升级时，`textureIdleSeconds` 取代 `pbrIdleSeconds`，默认按 300 秒计时。开启详细日志后，搜索 `TaCZ BCn` 即可核对上传格式与回收原因。

BC7、BC3、BC1 都有损。后台压缩的结果可以缓存在系统内存中，超出显存预算时无需再从显卡读回。因闲置超时而释放的贴图同时清除缓存。解码、编码和上传时会短暂使用额外内存和显存。

## 构建

在仓库根目录运行 Gradle Wrapper。Linux 和 macOS 把 `.\gradlew.bat` 换成 `./gradlew`。

| 目标 | JDK | 构建命令 | 产物目录 |
| --- | --- | --- | --- |
| 1.21.1 NeoForge | 21 | `.\gradlew.bat -p neoforge build` | `neoforge/build/libs/` |
| 1.20.1 Forge | 17 | `.\gradlew.bat build` | `build/libs/` |
| 1.21.1 Fabric | 21 | `.\gradlew.bat -p fabric "-PminecraftVersion=1.21.1" build` | `fabric/build/1.21.1/libs/` |
| 1.20.1 Fabric | 17 | `.\gradlew.bat -p fabric "-PminecraftVersion=1.20.1" build` | `fabric/build/1.20.1/libs/` |

Fabric 使用 Loom 和 Mojang 官方映射。构建时可附加 `"-PrefabricatedJar=D:/path/to/tacz-refabricated.jar"`，让测试直接检查对应版本的 Refabricated 发行包。它会检查关键方法签名和两种方块模型的构造函数，第三方 JAR 不会被打进成品。

可选的 GPU 检查需要图形桌面和本地 TaCZ 默认枪包。把参数改为你的实际路径。

```powershell
.\gradlew.bat -p neoforge verifyGpu -PtaczAssets="D:/path/to/tacz_default_gun/assets/tacz"
.\gradlew.bat verifyGpu -PtaczAssets="D:/path/to/tacz_default_gun/assets/tacz"
```

## 许可证

本项目的模组代码和文档采用 [MIT 许可证](LICENSE)。[Gradle Wrapper](gradle/wrapper/LICENSE) 沿用 Apache 2.0。Minecraft、TaCZ、枪包、光影和第三方模组的权利归各自作者，仓库不分发这些资源。
