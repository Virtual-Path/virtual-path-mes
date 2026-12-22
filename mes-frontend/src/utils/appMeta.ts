/** 应用元信息（版本号、开源作者与仓库链接统一出口：侧栏 / 登录页 / 设置页共用） */
export const APP_NAME = 'Virtual Path MES'
export const APP_VERSION = '1.1.1'

/* ===== 开源信息 ===== */
export const AUTHOR_NAME = 'xianshi3'
export const AUTHOR_DISPLAY_NAME = 'Reality'
export const AUTHOR_URL = 'https://github.com/xianshi3'
export const GITHUB_OWNER = 'Virtual-Path'
export const GITHUB_REPO = 'virtual-path-mes'
export const REPO_URL = `https://github.com/${GITHUB_OWNER}/${GITHUB_REPO}`
export const LICENSE_NAME = 'MIT License'
export const LICENSE_URL = `${REPO_URL}/blob/master/LICENSE`
export const RELEASES_URL = `${REPO_URL}/releases`
export const ISSUES_URL = `${REPO_URL}/issues`
export const CONTRIBUTING_URL = `${REPO_URL}/blob/master/CONTRIBUTING.md`
export const CHANGELOG_URL = `${REPO_URL}/blob/master/docs/CHANGELOG.md`
export const CONTRIBUTORS_TEXT = 'xianshi3、NeonKern3l 与 Virtual Path MES 贡献者'
export const DOCS_URL = `${REPO_URL}/tree/master/docs`

export interface Contributor {
  login: string
  url: string
  avatar: string
}

export const CONTRIBUTORS: Contributor[] = [
  {
    login: 'xianshi3',
    url: 'https://github.com/xianshi3',
    avatar: '/contributors/xianshi3.png',
  },
  {
    login: 'NeonKern3l',
    url: 'https://github.com/NeonKern3l',
    avatar: '/contributors/neonkern3l.png',
  },
]

export interface DocLink {
  title: string
  desc: string
  url: string
}

export const DOC_LINKS: DocLink[] = [
  { title: '项目说明 README', desc: '系统简介、功能模块、技术栈与快速开始', url: `${REPO_URL}/blob/master/README.md` },
  { title: '开发指南', desc: '本地环境、微服务启动、接口调试与开发规范', url: `${REPO_URL}/blob/master/docs/DEVELOPMENT.md` },
  { title: '部署文档', desc: 'Docker Compose 部署、环境变量与生产配置', url: `${REPO_URL}/blob/master/docs/DEPLOYMENT.md` },
  { title: '更新日志', desc: '版本历史、功能演进与变更记录', url: CHANGELOG_URL },
  { title: '开发启动器说明', desc: 'npm run dev 一键启动器命令与参数', url: `${REPO_URL}/blob/master/scripts/README.md` },
  { title: '数据库脚本说明', desc: 'init.sql 与 V*.sql 增量迁移脚本', url: `${REPO_URL}/blob/master/sql/README.md` },
  { title: '参与贡献指南', desc: '贡献流程、代码规范与 Pull Request 要求', url: CONTRIBUTING_URL },
  { title: '开源协议 MIT License', desc: '允许学习、商用与二次开发，保留版权与许可声明', url: LICENSE_URL },
]
