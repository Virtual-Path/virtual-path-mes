// 必须使用 jsdom：happy-dom 的 HTML 解析会让 DOMPurify 退化（连 <h1>/<b> 都会被误删），
// 那样测出来的"通过"是没有意义的假阳性。
// @vitest-environment jsdom
import { describe, it, expect } from 'vitest'
import { renderSafeMarkdown } from '@/utils/markdown'

/**
 * 回归测试：marked 自 v5 起不再过滤 XSS，
 * 因此所有进入 v-html 的 Markdown 必须经由 renderSafeMarkdown 消毒。
 * 这里的用例覆盖此前正则黑名单被实证绕过的几种载荷。
 */
describe('renderSafeMarkdown (XSS 消毒)', () => {
  it('丢弃 <script> 标签', () => {
    const html = renderSafeMarkdown('<script>alert(1)</script>')
    expect(html).not.toContain('<script')
    expect(html).not.toContain('alert(1)')
  })

  it('丢弃带引号的 on* 事件属性', () => {
    const html = renderSafeMarkdown('<img src=x onerror="alert(1)">')
    expect(html).not.toContain('onerror')
    expect(html).not.toContain('alert(1)')
  })

  it('丢弃不带引号的 on* 事件属性', () => {
    const html = renderSafeMarkdown('<img src=x onerror=alert(1)>')
    expect(html).not.toContain('onerror')
    expect(html).not.toContain('alert(1)')
  })

  it('丢弃 javascript: 协议的链接', () => {
    const html = renderSafeMarkdown('[点我](javascript:alert(1))')
    expect(html).not.toContain('javascript:')
  })

  it('丢弃 iframe / srcdoc', () => {
    const html = renderSafeMarkdown('<iframe srcdoc="<script>alert(1)</script>"></iframe>')
    expect(html).not.toContain('<iframe')
    expect(html).not.toContain('srcdoc')
  })

  it('丢弃 details/ontoggle 这类隐蔽载荷', () => {
    const html = renderSafeMarkdown('<details open ontoggle=alert(1)>x</details>')
    expect(html).not.toContain('ontoggle')
  })

  it('保留正常 Markdown 结构', () => {
    const html = renderSafeMarkdown('# 标题\n\n**加粗** 与 `代码`')
    expect(html).toContain('<h1>标题</h1>')
    expect(html).toContain('<strong>加粗</strong>')
    expect(html).toContain('<code>代码</code>')
  })

  it('保留安全的 http(s) 链接', () => {
    const html = renderSafeMarkdown('[文档](https://example.com)')
    expect(html).toContain('href="https://example.com"')
  })

  it('空输入返回空串', () => {
    expect(renderSafeMarkdown('')).toBe('')
  })
})