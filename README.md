# 咒术觉醒 → Forge 1.20.1 移植（jujutsuenhancement）

把基岩版附加包「咒术觉醒 / Jujutsu Awakening 1.84.5」原样移植到 Forge 1.20.1（Forge 47.4 / JDK 17 / GeckoLib 4.8.4）。
数值、粒子、音效、镜头、动画、CG、AI 全部来自基岩包；只省略开局菜单画面。原模组 JujutsuCraft ver51 不改。

## 做法
基岩命令引擎（`com.jujutsuenhancement.bfn`）在服务端直接运行基岩的 mcfunction 与 JS 世界规则；客户端用基岩的几何、贴图、动画、粒子、渲染控制器。

## 打包（只在 GitHub Actions 里编译）
- 推 `main` → Actions → 取 `ci-output` 分支里的 jar：
  `jujutsuenhancement-0.1.0.jar`（主包）、`-assets1/2/3.jar`（资源包）、`-skin.jar`（皮肤/服饰附属包）。
- 主包 + 资源包 + 附属包可解压合并成一个完整模组（`tools/merge/merge.bat|ps1`）。

## 目录
- `src/main/java/.../bfn` 命令引擎、实体运行时、招式脚本事件
- `src/main/java/.../client` 渲染、粒子、动画、界面
- `src/main/java/.../skin` 皮肤/服饰附属包（单独打包）
- `tools/` 从基岩包生成资源与数据的脚本
- `AI协作/` 多 AI 协作区：任务板、当前状态、各 AI 的日志与成果（只有 Claude 推 main）
- `docs/archive/` 早期阶段的检查点、审计、修复记录（历史资料）
