// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ElementPlus, { ElMessageBox } from 'element-plus'
import { i18n } from '@/i18n'
import { mountComponent, flushPromises } from '@/test/mount'
import AiGenerateDialog from './AiGenerateDialog.vue'
import type { OrchestratorResult, ScenarioSummary } from '@/api/scenario'

const generateScenario = vi.fn()
const approveOrchestratorRun = vi.fn()

vi.mock('@/api/scenario', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/scenario')>()
  return {
    ...actual,
    generateScenario: (...args: unknown[]) => generateScenario(...args),
    approveOrchestratorRun: (...args: unknown[]) => approveOrchestratorRun(...args),
  }
})

const scenarios: ScenarioSummary[] = [
  { scenarioId: 'line-a', name: 'Line A', stationCount: 4, productCount: 2, orderCount: 9 },
  { scenarioId: 'line-b', name: 'Line B', stationCount: 3, productCount: 1, orderCount: 5 },
]

const result: OrchestratorResult = {
  runId: 'orch-1',
  traceRef: 'trace-1',
  recommended: 'cand-b',
  candidates: [
    {
      scenarioId: 'cand-b',
      valid: true,
      violations: [],
      runId: 'run-b',
      kpis: { throughput: 14, custom: 'x' },
      score: 88.5,
      rank: 1,
      recommended: true,
    },
    {
      scenarioId: 'cand-a',
      valid: false,
      violations: [{ code: 'CAPACITY', severity: 'error', message: 'Over capacity', entityIds: ['ST-1'], fixHint: 'Add shift' }],
      runId: 'run-a',
      kpis: { throughput: 10 },
      score: 60,
      rank: 2,
      recommended: false,
    },
  ],
}

const bodyText = () => (document.body.textContent || '').replace(/\s+/g, ' ')

const findButton = (root: ParentNode, text: string): HTMLButtonElement | undefined =>
  Array.from(root.querySelectorAll('button')).find((button) => (button.textContent || '').replace(/\s+/g, ' ').includes(text)) as
    | HTMLButtonElement
    | undefined

const setGoal = async (host: HTMLElement, value: string) => {
  const textarea = host.querySelector('textarea') as HTMLTextAreaElement
  textarea.value = value
  textarea.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

const mountDialog = (onGenerated = vi.fn()) => {
  const mounted = mountComponent(AiGenerateDialog, {
    props: { modelValue: true, scenarios, onGenerated },
    plugins: [ElementPlus, i18n],
  })
  return { ...mounted, onGenerated }
}

beforeEach(() => {
  i18n.global.locale.value = 'zh-CN'
  document.body.innerHTML = ''
  generateScenario.mockReset()
  approveOrchestratorRun.mockReset()
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('AiGenerateDialog', () => {
  it('requires a goal, submits the form and renders candidates with the recommendation', async () => {
    generateScenario.mockResolvedValue(result)
    const { host, unmount, onGenerated } = mountDialog()
    await flushPromises()

    // Empty goal is rejected client-side.
    findButton(host, '开始生成')!.click()
    await flushPromises()
    expect(generateScenario).not.toHaveBeenCalled()
    expect(bodyText()).toContain('请输入生成目标')

    await setGoal(host, '  Boost throughput 20%  ')
    findButton(host, '开始生成')!.click()
    await flushPromises()
    await flushPromises()

    expect(generateScenario).toHaveBeenCalledWith({
      goal: 'Boost throughput 20%',
      baseScenarioId: undefined,
      variants: 2,
      saveSnapshot: true,
    })
    expect(onGenerated).toHaveBeenCalledWith(result)

    const text = bodyText()
    expect(text).toContain('AI 方案生成')
    expect(text).toContain('AI 生成结果')
    expect(text).toContain('orch-1')
    expect(text).toContain('trace-1')
    expect(text).toContain('推荐方案')
    expect(text).toContain('cand-b')
    expect(text).toContain('cand-a')
    expect(text).toContain('88.5')
    expect(text).toContain('吞吐量')
    expect(text).toContain('14')
    expect(text).toContain('custom')
    expect(text).toContain('通过校验')
    expect(text).toContain('未通过校验')
    expect(text).toContain('CAPACITY')
    expect(text).toContain('Over capacity')
    expect(text).toContain('Add shift')
    expect(text).toContain('ST-1')
    expect(text).toContain('违规项（1）')
    expect(text).not.toContain('请输入生成目标')

    // Only the recommended candidate card is highlighted and flagged.
    const cards = Array.from(host.querySelectorAll('.candidate-card'))
    expect(cards).toHaveLength(2)
    expect(cards[0].classList.contains('recommended')).toBe(true)
    expect(cards[0].getAttribute('data-scenario-id')).toBe('cand-b')
    expect(cards[0].textContent).toContain('推荐')
    expect(cards[1].classList.contains('recommended')).toBe(false)
    expect(cards[0].querySelector('.cand-rank')?.textContent).toContain('#1')
    expect(cards[1].querySelector('.cand-rank')?.textContent).toContain('#2')
    unmount()
  })

  it('shows a loading state while generating', async () => {
    let resolveGeneration!: (value: OrchestratorResult) => void
    generateScenario.mockReturnValue(
      new Promise<OrchestratorResult>((resolve) => {
        resolveGeneration = resolve
      }),
    )
    const { host, unmount } = mountDialog()
    await flushPromises()

    await setGoal(host, 'Balance line')
    findButton(host, '开始生成')!.click()
    await flushPromises()

    const busyButton = findButton(host, '生成中，请稍候...')
    expect(busyButton).toBeTruthy()
    expect(busyButton?.disabled).toBe(true)
    expect(bodyText()).not.toContain('AI 生成结果')

    // Clicking again while busy does not submit a second request.
    busyButton!.click()
    await flushPromises()
    expect(generateScenario).toHaveBeenCalledTimes(1)

    resolveGeneration({ runId: 'orch-2', candidates: [] })
    await flushPromises()
    await flushPromises()

    expect(bodyText()).toContain('AI 生成结果')
    expect(bodyText()).toContain('orch-2')
    expect(bodyText()).toContain('暂无候选方案')
    unmount()
  })

  it('shows API errors and recovers on a later successful run', async () => {
    generateScenario.mockRejectedValueOnce(new Error('AI service unavailable')).mockResolvedValueOnce(result)
    const { host, unmount } = mountDialog()
    await flushPromises()

    await setGoal(host, 'Reduce WIP')
    findButton(host, '开始生成')!.click()
    await flushPromises()
    await flushPromises()

    expect(bodyText()).toContain('AI service unavailable')
    expect(host.querySelector('.ai-result')).toBeNull()

    findButton(host, '开始生成')!.click()
    await flushPromises()
    await flushPromises()

    expect(bodyText()).not.toContain('AI service unavailable')
    expect(bodyText()).toContain('AI 生成结果')
    expect(bodyText()).toContain('cand-b')
    unmount()
  })

  it('shows pending approval status and approves the run after confirmation while keeping candidates', async () => {
    generateScenario.mockResolvedValue(result)
    const confirmSpy = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
    let resolveApproval!: (value: OrchestratorResult) => void
    approveOrchestratorRun.mockReturnValue(
      new Promise<OrchestratorResult>((resolve) => {
        resolveApproval = resolve
      }),
    )
    const { host, unmount } = mountDialog()
    await flushPromises()

    await setGoal(host, 'Boost throughput')
    findButton(host, '开始生成')!.click()
    await flushPromises()
    await flushPromises()

    const badge = () => host.querySelector('[data-testid="approval-badge"]')
    const approveBtn = () => host.querySelector<HTMLButtonElement>('[data-testid="approve-run"]')!
    expect(badge()?.textContent).toContain('未批准')
    expect(approveBtn().disabled).toBe(false)
    expect(approveBtn().textContent).toContain('批准')
    expect(host.querySelector('[data-testid="approval-by"]')).toBeNull()

    // Confirmation is required before calling the API.
    approveBtn().click()
    await flushPromises()
    expect(confirmSpy).toHaveBeenCalledTimes(1)
    expect(String(confirmSpy.mock.calls[0][0])).toContain('orch-1')
    expect(approveOrchestratorRun).toHaveBeenCalledWith('orch-1')

    // Loading state: button is busy/disabled and a second click is ignored.
    await flushPromises()
    expect(approveBtn().classList.contains('is-loading')).toBe(true)
    expect(approveBtn().disabled).toBe(true)
    approveBtn().click()
    await flushPromises()
    expect(approveOrchestratorRun).toHaveBeenCalledTimes(1)

    resolveApproval({
      runId: 'orch-1',
      traceRef: 'trace-1',
      approved: true,
      approvedAt: '2026-12-26T08:30:00Z',
      approvedBy: 'admin',
      candidates: [],
    })
    await flushPromises()
    await flushPromises()

    expect(badge()?.textContent).toContain('已批准')
    expect(host.querySelector('[data-testid="approval-by"]')?.textContent).toBe('admin')
    expect(host.querySelector('[data-testid="approval-at"]')?.textContent).toMatch(/2026-12-2[56] \d{2}:\d{2}/)
    expect(approveBtn().disabled).toBe(true)
    expect(approveBtn().textContent).toContain('已批准')
    // Candidates from the generation result are preserved after merging approval fields.
    expect(host.querySelectorAll('.candidate-card')).toHaveLength(2)
    expect(bodyText()).not.toContain('批准失败')
    confirmSpy.mockRestore()
    unmount()
  })

  it('does not approve when the confirmation dialog is cancelled', async () => {
    generateScenario.mockResolvedValue(result)
    const confirmSpy = vi.spyOn(ElMessageBox, 'confirm').mockRejectedValueOnce('cancel' as never)
    const { host, unmount } = mountDialog()
    await flushPromises()

    await setGoal(host, 'Cancel approval')
    findButton(host, '开始生成')!.click()
    await flushPromises()
    await flushPromises()

    host.querySelector<HTMLButtonElement>('[data-testid="approve-run"]')!.click()
    await flushPromises()
    await flushPromises()

    expect(confirmSpy).toHaveBeenCalledTimes(1)
    expect(approveOrchestratorRun).not.toHaveBeenCalled()
    expect(host.querySelector('[data-testid="approval-badge"]')?.textContent).toContain('未批准')
    confirmSpy.mockRestore()
    unmount()
  })

  it('shows approval errors, stays pending and recovers on retry', async () => {
    generateScenario.mockResolvedValue(result)
    const confirmSpy = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
    approveOrchestratorRun
      .mockRejectedValueOnce(new Error('orchestrator unavailable'))
      .mockResolvedValueOnce({ runId: 'orch-1', approved: true, approvedAt: '2026-12-26T09:00:00Z', approvedBy: 'bob', candidates: [] })
    const { host, unmount } = mountDialog()
    await flushPromises()

    await setGoal(host, 'Retry approval')
    findButton(host, '开始生成')!.click()
    await flushPromises()
    await flushPromises()

    host.querySelector<HTMLButtonElement>('[data-testid="approve-run"]')!.click()
    await flushPromises()
    await flushPromises()
    await flushPromises()

    expect(host.querySelector('[data-testid="approve-error"]')?.textContent).toContain('orchestrator unavailable')
    expect(host.querySelector('[data-testid="approval-badge"]')?.textContent).toContain('未批准')
    const retryBtn = host.querySelector<HTMLButtonElement>('[data-testid="approve-run"]')!
    expect(retryBtn.disabled).toBe(false)

    retryBtn.click()
    await flushPromises()
    await flushPromises()
    await flushPromises()

    expect(approveOrchestratorRun).toHaveBeenCalledTimes(2)
    expect(host.querySelector('[data-testid="approve-error"]')).toBeNull()
    expect(host.querySelector('[data-testid="approval-badge"]')?.textContent).toContain('已批准')
    expect(host.querySelector('[data-testid="approval-by"]')?.textContent).toBe('bob')
    confirmSpy.mockRestore()
    unmount()
  })

  it('disables approval when the generation result has no run id', async () => {
    generateScenario.mockResolvedValue({ runId: '', candidates: [] })
    const { host, unmount } = mountDialog()
    await flushPromises()

    await setGoal(host, 'No run id')
    findButton(host, '开始生成')!.click()
    await flushPromises()
    await flushPromises()

    const btn = host.querySelector<HTMLButtonElement>('[data-testid="approve-run"]')!
    expect(btn.disabled).toBe(true)
    expect(host.querySelector('[data-testid="approval-badge"]')?.textContent).toContain('未批准')
    unmount()
  })
})
