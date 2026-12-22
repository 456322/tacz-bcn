# TaCZ 其他显存分配

本文记录 0.2.0 的优化前基线。0.3.0 已加入 PBR 和瞄具空闲回收、枪械 HUD 压缩。当前设置和实测结果见[使用说明](../README.md)。

测试使用 Minecraft 1.20.1、Forge 47.3.27、TaCZ BCn 0.2.0 默认设置、RTX 4070 Laptop、Oculus 1.8.0、Embeddium 0.3.31、Complementary Unbound r5.8.1 的 labPBR 模式和 Accelerated Rendering 1.0.18-alpha。TaCZ 1.1.8-hotfix2 搭配 Mesh Loader 0.1.8，1.2.0-hotfix2 搭配 0.3.0。

**结论**　在这个组合里，使用过的 PBR 材质图和大尺寸 HUD 值得优先检查。1.2.0 还增加了随屏幕分辨率增长的瞄具缓冲。连续两次重载相同资源，测试范围内的纹理总量和加速网格缓冲容量都没有逐轮增加。

[分阶段测量数据](vram.csv) 使用字节为单位。纹理的 `total` 行是各分类的合计，`all` 和 `reload-all` 是不同时间的快照。镜片的 `depth_stencil_components` 仅记录有效分量，容量估算见下文。不同快照、合计与各分项请勿重复相加。

## 默认枪包贴图

在隔离的 Forge 客户端主菜单创建 Oculus 主世界管线，测试程序临时模拟世界渲染状态，逐张调用管线的材质绑定路径。按 OpenGL 纹理 ID 去重，用实际压缩字节数或分辨率乘以各通道位数统计第 0 级，检查第 1 级未分配。过滤共享占位图时也排除了一张 1×1 法线图，差异为 4 字节。

| 分类 | 1.1.8-hotfix2 张数 | MiB | 1.2.0-hotfix2 张数 | MiB |
| --- | ---: | ---: | ---: | ---: |
| 高光与材质参数 `_s` | 170 | 64.37 | 210 | 79.38 |
| 法线与附加通道 `_n` | 114 | 45.39 | 120 | 47.50 |
| 枪械 HUD | 55 | 23.15 | 71 | 26.30 |
| 已压缩的模型底图 | 165 | 17.55 | 205 | 22.11 |
| 背包、配件和弹药图标 | 181 | 2.35 | 228 | 2.93 |
| 小于压缩阈值的模型底图 | 97 | 0.93 | 118 | 1.12 |
| **上述项目合计** | | **153.74** | | **179.35** |

统计覆盖 [TexturePolicy](../src/main/java/dev/taczbcn/TexturePolicy.java) 的模型目录、配套 PBR 图、枪械 HUD 和物品栏图标。数据表示**逐张加载所有样本**时的纹理负载。常规游戏按需加载。主菜单初始时这些路径的占用为 0，单独请求 AK-47 主图、LOD、HUD、图标和 PBR 材质后为 **0.78 MiB**。没有计入 Minecraft 共享图集、光影包的全场景缓冲、驱动开销或其他枪包。

- 全部加载后，法线和高光合计分别为 109.76 和 126.88 MiB，约占表中总量的 71%。未绑定 PBR 材质的场景不能直接套用此数。
- 两次资源重载后，两版的 PBR 缓存都清空，模型底图、HUD 和图标仍分别合计 43.98 和 52.46 MiB。重新请求 AK-47 只增加 0.50 MiB 的配套 PBR 图。再逐张请求全部材质后回到表中总量。
- 1.2.0 的 78 张法线图只有 Alpha 变化，另有 33 张的 RGB 也在变化。法线 Alpha 和高光多通道都可能有材质含义。直接用 BC5 处理整批法线会丢失额外通道。两类材质图逐像素完全重复的部分合计不足 1 MiB。
- 1.2.0 最大的三张 HUD 为 M95、Vector 45 和 Rhino 357，尺寸分别为 1547×516、1537×512 和 1299×433。适合优先做按需驻留测试。若全量改用 BC3，按 4×4 块估算可从 26.30 降至 6.59 MiB，需单独检查细线、文字和透明边缘。

## 瞄具与热成像

TaCZ 1.2.0 的 [镜片捕获](../../src/main/java/com/tacz/guns/client/renderer/scope/ScopeLensRenderer.java#L134) 每个同帧成功捕获的镜片槽保留一套全屏颜色和深度模板纹理。调用实际分配函数，在 1080p、1440p、4K 和回到 1080p 时读取到 `RGBA8` 和 `DEPTH32F_STENCIL8`。后者有 40 位有效分量，实际存储常按 64 位估算。下表按颜色 4 字节和深度模板 8 字节计算，属于容量估算，显卡驱动可以采用不同的布局。

| 分辨率 | 单镜片 MiB | 热成像掩码 MiB | 共享边缘图 MiB | 三项合计 MiB |
| --- | ---: | ---: | ---: | ---: |
| 1920×1080 | 23.73 | 7.91 | 2.00 | 33.64 |
| 2560×1440 | 42.19 | 14.06 | 2.00 | 58.25 |
| 3840×2160 | 94.92 | 31.64 | 2.00 | 128.56 |

- [边缘处理](../../src/main/java/com/tacz/guns/client/renderer/scope/ScopeLensContour.java#L65) 使用两张 512² RGBA8，共 2 MiB，多个镜片共享。实际调用后检查了两个 GL 对象。
- [热成像](../../src/main/java/com/tacz/guns/client/renderer/scope/ScopeThermalRenderer.java#L77) 在满足第一人称热成像开镜条件时单独创建全屏颜色掩码，借用场景深度。表中用相同构造参数创建颜色目标核对格式，没有在世界中触发真实热成像。普通光学镜无需这张图。
- 实测同尺寸复用同一捕获目标。结束一帧、空闲和资源重载后，镜片与边缘纹理仍有效。调用 [退出世界时使用的 close](../../src/main/java/com/tacz/guns/client/event/ClientGunTimeResetEvent.java#L32) 后四个 GL 纹理均已释放。镜片池按同帧峰值留存，并非每切换一把枪都创建一套。
- 1.1.8 没有这三套独立目标。两版都可能通过 [RenderHelper](../../src/main/java/com/tacz/guns/util/RenderHelper.java#L52) 开启主目标的模板测试。主场景已有的颜色与深度缓冲不重复计数。

## 模型和网格

在同一配置的独立客户端中，用各枪械展示文件解析主模型，遍历根节点下的所有立方体，以同一光照、同一渲染类型提交给 [加速网格路径](../../src/main/java/com/tacz/guns/mixin/client/ar/BedrockPartMixin.java#L108)。通过 Accelerated Rendering 的 `ServerMesh.Builder` 查询共享网格池的写入位置，并用 OpenGL `GL_BUFFER_SIZE` 读取缓冲容量。这里统计的是一次受控的网格提交实验，未包含全部配件、不同光照组合、帧间工作缓冲和场景物品。

| 负载 | 模型数 | 立方体数 | 已写入 MiB | 已申请容量 MiB |
| --- | ---: | ---: | ---: | ---: |
| 两版单独提交 AK-47 | 1 | 761 | 0.35 | 0.50 |
| 1.1.8-hotfix2 默认主模型 | 54 | 31,153 | 17.59 | 32 |
| 1.2.0-hotfix2 默认主模型 | 70 | 47,312 | 26.14 | 32 |

- 测试配置为实体网格 `SERVER`、去重 `MERGED`。再次提交相同模型、资源重载后再提交，两轮测试的写入量和容量均保持不变。这个缓冲归快速渲染模组管理。不能把已经写入的部分和申请容量再相加。
- Mesh Loader 0.3.0 的 `PolyMeshModel` 强制走顶点消费者路径。虽然类中保留了按光照缓存 VBO 的旧代码，不能按每个网格八份 VBO 计算。本次使用的 0.1.8 在请求直接 VBO 时仍可走旧路径。没有把第三方高面数枪包的开销推算进上表。
- TaCZ 的 `BufferBuilder`、GLTF 解析缓冲和几何对象还会占用 Java 堆或 CPU 原生内存。表中仅统计实际 GPU 网格缓冲。

## 展示柜和物品 VBO

以下为 TaCZ 1.2.0-hotfix2 源码与内置 SimpleBedrockModel 2.6.3 发布包的缓存策略。没有在世界内摆放展示柜来测量峰值。TaCZ 1.1.8-hotfix2 内置 SimpleBedrockModel 2.2.2，未发现这两处新入口。

| 场景 | 默认配置 | 空闲缓存策略 |
| --- | --- | --- |
| [展示柜、挂板](../../src/main/java/com/tacz/guns/client/renderer/block/DisplayGunMeshGroup.java#L37) | `EnableExperimentalDisplayGunVbo = true` | 按组保留 300 秒，最多 128 条、估算 512 MiB |
| [第三人称持枪、掉落物、固定展示](../../src/main/java/com/tacz/guns/client/renderer/item/ExternalGunItemVboRenderer.java#L21) | `EnableStaticItemGunVbo = true` | TaCZ 指定 300 秒，共享静态缓存最多 128 条、估算 256 MiB |

展示柜采用 `WorldMeshStrategy.INSTANCE`。专属 `GeometryCache` 根据 `MeshSink.estimatedBytes()` 计算空闲条目的权重。**512 MiB 是空闲缓存预算**，启动时按需分配，活跃条目另计。物品路径使用 `StaticMeshCache`，还有独立的 256 MiB 驻留准入预算。这些数值不能直接相加作为显存实测值。

两条路径都可能把淘汰的 VBO 交回 `VertexBufferPool`。SBM 2.6.3 按顶点格式保存待复用对象，在池中没发现独立的数量或字节上限。场景规模缩小后可能仍保留峰值时的缓冲。世界卸载会清理相关资源。要排查展示柜附近的持续高占用，应分别测量活跃几何、空闲条目和池内缓冲。

## 优化顺序

1. 开光影时优先评估大尺寸 PBR 图的按需加载和空闲回收。回收时需要同步 Oculus 的材质绑定及回退图，保留法线、高光和透明通道。
2. 对大尺寸 HUD 做独立的可选策略，先检查文字与边缘。把默认压缩阈值调低，在新版默认枪包中最多只会触及 1.12 MiB 的剩余模型贴图。
3. 1.2.0 的高分辨率场景优先回收长时间不用的镜片槽与热成像掩码。[热成像着色器](../../src/main/resources/assets/tacz/shaders/core/scope_lens.fsh#L106) 只读取掩码红通道，可试验 R8 目标。4K 每张理论节省 23.73 MiB，需要复查深度附件与光影兼容。
4. 快速渲染的缓存重复提交稳定，优先保留复用。要确认长期增长，还需在真实世界持续切换不同枪包、展示柜组合和光照状态，并跟踪缓存淘汰。此次没有修改游戏配置或 BCn 的运行逻辑。
