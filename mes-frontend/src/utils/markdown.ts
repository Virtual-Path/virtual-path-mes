import createDOMPurify from 'dompurify'
import { marked } from 'marked'
import type { Config } from 'dompurify'

/**
 * AI 返回的 Markdown 允许渲染的标签白名单。
 * 刻意不包含 img / iframe / object / embed / script 等可发起请求或执行脚本的元素。
 */
const SAFE_TAGS = [
  'p', 'br', 'hr',
  'strong', 'em', 'del', 'code', 'pre', 'blockquote',
  'h1', 'h2', 'h3', 'h4', 'h5', 'h6',
  'ul', 'ol', 'li',
  'a',
  'table', 'thead', 'tbody', 'tr', 'th', 'td',
  'span', 'div',
]

/** 允许保留的属性，同样只保留无执行能力的展示类属性 */
const SAFE_ATTR = ['href', 'title', 'class']

/**
 * DOMPurify 在没有 DOM 的环境（SSR / Node 测试）中，默认导出是**工厂函数**而非
 * 已绑定的实例，直接调用 `.sanitize` 会抛错。这里按需解析出可用的实例，
 * 并缓存下来，避免每次渲染都重新绑定。
 */
type Purifier = ReturnType<typeof createDOMPurify>
let purifier: Purifier | null = null

function getPurifier(): Purifier {
  if (purifier) return purifier
  const mod = createDOMPurify as unknown as Purifier & typeof createDOMPurify
  purifier = typeof mod.sanitize === 'function'
    ? mod
    : mod(typeof window !== 'undefined' ? window : undefined)
  return purifier
}

/** DOMPurify 消毒选项：只保留无执行能力的展示类标签与属性 */
const PURIFY_CONFIG: Config = {
  ALLOWED_TAGS: SAFE_TAGS,
  ALLOWED_ATTR: SAFE_ATTR,
}

/**
 * Markdown → 安全 HTML。
 *
 * `marked` 自 v5 起不再做 XSS 过滤，其输出**必须**经过 DOMPurify 才能进入 `v-html`。
 * 这里统一收敛入口，避免各视图自行拼正则黑名单（黑名单可被 `javascript:`、
 * 无引号事件属性、`<iframe srcdoc>` 等轻易绕过）。
 */
export function renderSafeMarkdown(text: string): string {
  if (!text) return ''
  // marked.parse 默认可能返回 Promise；显式关闭 async 保证同步返回字符串
  // breaks/gfm 保留原先全局 setOptions 的渲染行为
  const html = marked.parse(String(text), {
    async: false,
    breaks: true,
    gfm: true,
  }) as string
  const p = getPurifier()
  if (!p.isSupported) {
    // 无 DOM 环境：宁可丢弃内容也不能返回未经消毒的 HTML
    console.warn('[markdown] DOMPurify 不可用，已跳过 Markdown 渲染')
    return ''
  }
  return p.sanitize(html, PURIFY_CONFIG)
}

/** 简易 Markdown → HTML 转换器（处理 AI 返回的格式化文本） */
export function mdToHtml(text: string): string {
  if (!text) return ''
  let html = text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')

  html = html.replace(/^#{5,}\s+(.+)$/gm, '<h6>$1</h6>')
  html = html.replace(/^####\s+(.+)$/gm, '<h5>$1</h5>')
  html = html.replace(/^###\s+(.+)$/gm, '<h4>$1</h4>')
  html = html.replace(/^##\s+(.+)$/gm, '<h3>$1</h3>')
  html = html.replace(/^#\s+(.+)$/gm, '<h2>$1</h2>')

  html = html.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')

  html = html.replace(/`([^`]+)`/g, '<code>$1</code>')

  // Horizontal rules
  html = html.replace(/^(-{3,}|\*{3,})$/gm, '<hr>')

  // Lists: numbered and bullet
  // 有序列表先打标记，避免数字被消费后无法区分 ol/ul
  html = html.replace(/^(\d+)\.\s+(.+)$/gm, '<li data-ord="$1">$2</li>')
  html = html.replace(/^[-*]\s+(.+)$/gm, '<li>$1</li>')

  // Wrap consecutive <li> tags
  html = html.replace(/((?:<li.*?<\/li>\s*)+)/g, (match) => {
    if (match.includes('data-ord')) {
      return '<ol>' + match.replace(/\s+data-ord="\d+"/g, '') + '</ol>'
    }
    return '<ul>' + match + '</ul>'
  })

  // Double newlines → paragraph breaks
  html = html.replace(/\n\n+/g, '</p><p>')
  // Single newlines → <br>
  html = html.replace(/\n/g, '<br>')

  // Wrap in paragraph
  html = '<p>' + html + '</p>'

  // Clean up empty paragraphs and extra breaks
  html = html.replace(/<p>\s*<\/p>/g, '')
  html = html.replace(/<p><br>\s*(<h[2-6]|<ul|<ol|<hr)/g, '$1')
  html = html.replace(/(<\/h[2-6]>|<\/ul>|<\/ol>|<\/hr>)\s*<br>\s*<p>/g, '$1<p>')

  return html
}
