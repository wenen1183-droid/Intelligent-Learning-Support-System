# 智能助学系统（Intelligent Learning Support System）

基于 AI 的助学平台，提供智能出题、自动批改、AI 学习助手与知识图解等能力。

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 21 · Spring Boot 3.3.5 · MyBatis-Plus 3.5.9 · MySQL 8 · JJWT · SpringDoc |
| 前端 | Vue 3.5 · TypeScript · Vite 6 · Element Plus · Pinia · Vue Router · Axios |
| 数据库 | MySQL 8，使用 database/ 下的 SQL 迁移脚本初始化 |

## 目录结构

```
backend/      Spring Boot 后端服务
frontend/     Vue 3 前端工程
database/     数据库初始化与迁移脚本（V1 ~ V11）
docs/         项目文档
```

## 快速开始

### 1. 初始化数据库

按文件名顺序执行 database/ 下的脚本：

```
00_prepare_database.sql
V1__init_schema.sql
V2__seed_data.sql
...（依次执行到 V11）
```

### 2. 启动后端

```bash
cd backend
cp .env.example .env    # 然后填写数据库密码、JWT 密钥等
mvn spring-boot:run
```

### 3. 启动前端

```bash
cd frontend
npm install
npm run dev
```

## 配置说明

所有敏感配置通过环境变量注入，参考 backend/.env.example。
请勿提交 .env 文件（已在 .gitignore 中排除）。

## 说明

本项目为课程 / 竞赛作品，代码仅供学习交流。