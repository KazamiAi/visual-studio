# 星港现场 · Starport Studio

面向 ACG 虚拟展台的角色设计与中文语音交互工作台。创作者可以为角色绑定声线，在展台里通过文字、麦克风或录音与角色交谈。

- **形象设计**　保存外观描述和参考图，生成概念图，导入已在 Cubism 绑定的 Live2D 模型。播报时联动口型与平静、微笑、惊讶三种表情。
- **声音调试**　上传 WAV 或 MP3 样音，剪选波形片段，对比同一句台词的不同版本。支持音高、语速、情感和 VITS 稳定性设置，样音用于试听对照。
- **资源库**　保存角色草稿、成品和声线，继续编辑或直接应用到展台，支持声音版本回退。
- **实时会话**　支持录音转写确认、增量字幕和插话打断。云端通过 WebRTC 接入 GPT Realtime，回复文本由本地引擎合成。

前端使用 Vue 3、Vite 和 PixiJS，后端使用 Java 21、Spring Boot、MyBatis-Plus 和 MySQL。

## Windows 快速启动

使用 Windows x64、PowerShell 7、JDK 21、Maven 3.9、Node.js 22.12+ 和 MySQL 8.0。将 MySQL 的 `bin` 目录加入 PATH，或通过环境变量 `ACG_MYSQL_EXE` 指定 `mysqld.exe` 的完整路径。

首次使用时在项目根目录运行以下命令。前两条命令安装本地语音识别、语音合成和 Live2D 运行资源，需要网络连接。

```powershell
pwsh -NoProfile -File ./scripts/install-offline.ps1
pwsh -NoProfile -File ./scripts/install-design-runtime.ps1
pwsh -NoProfile -File ./start.ps1
```

打开 [本地展台](http://127.0.0.1:8088)，可先问“极光舱有什么”。后续启动只需运行第三条命令。麦克风需要浏览器授权。未安装对应运行资源时，语音识别和 Live2D 展示不可用，语音合成会尝试使用浏览器语音。

## 数据与模型

- 默认在用户目录的 `.starport-studio` 下初始化独立数据库及运行资源，数据库仅监听本机 `33307`。可用 `ACG_RUNTIME_DIR` 指定统一的绝对路径，或用 `ACG_MYSQL_PORT` 调整端口。上传素材存入项目的 `.local/assets`。
- 使用现有 MySQL 时，先创建 UTF-8 空库，再设置 `ACG_DB_URL`（JDBC URL）、`ACG_DB_USER`、`ACG_DB_PASSWORD`。后端自动建表。
- 未设置 `OPENAI_API_KEY` 时使用本地展品规则、Vosk 转写和模板概念图。需要云端时在后端进程设置该变量，并按账号权限配置 `ACG_REALTIME_MODEL`、`ACG_TRANSCRIBE_MODEL`、`ACG_IMAGE_MODEL`。对话、音频或参考图会按所用功能发往云端。
- 分开开发时，在根目录运行 `pwsh -NoProfile -File ./start.ps1 -Dev`，另开终端进入 `frontend` 运行 `npm run dev`。访问 [开发页面](http://127.0.0.1:5173)。可通过 `GET /api/studio` 查看当前模式和语音能力。

## 运行资源

仓库保留本地概念图模板。语音模型、Cubism Core 和 Haru 示例由安装脚本单独下载。请使用有授权的模型、图像和音频，并查看 [Live2D 示例使用条件](https://www.live2d.com/en/learn/sample/model-terms/)。

This content uses sample data owned and copyrighted by Live2D Inc. The sample data are utilized in accordance with terms and conditions set by Live2D Inc. This content itself is created at the author’s sole discretion.
