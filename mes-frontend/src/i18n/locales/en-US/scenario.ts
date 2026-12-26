/**
 * Scenario Workbench (M4) translations.
 * Convention: the key is the original Simplified Chinese UI string; zh-CN reuses the key verbatim.
 */
export default {
  // Page header / actions
  '基于离散事件仿真评估产能方案，支持方案校验、快照、仿真对比与 AI 方案生成':
    'Evaluate capacity scenarios with discrete-event simulation: validation, snapshots, run comparison and AI scenario generation',
  'JSON 导入': 'Import JSON',
  'AI 生成方案': 'Generate with AI',
  '校验': 'Validate',
  '查看 JSON': 'View JSON',
  '运行仿真': 'Run Simulation',
  '快照': 'Snapshots',
  '对比': 'Compare',
  '对比所选 ({n})': 'Compare Selected ({n})',
  '查看结果': 'View Result',

  // Scenario list
  '方案列表': 'Scenarios',
  '方案 ID': 'Scenario ID',
  '方案名称': 'Scenario Name',
  '工位数': 'Stations',
  '产品数': 'Products',
  '订单数': 'Orders',
  '暂无方案，点击“JSON 导入”创建或使用“AI 生成方案”': 'No scenarios yet. Import JSON or generate one with AI.',
  '加载方案列表失败': 'Failed to load scenarios',

  // Runs & comparison section
  '仿真运行与对比': 'Simulation Runs & Comparison',
  '全部方案': 'All Scenarios',
  '运行 ID': 'Run ID',
  '所属方案': 'Scenario',
  '种子': 'Seeds',
  'KPI 摘要': 'KPI Summary',
  '暂无仿真运行记录': 'No simulation runs yet',
  '加载仿真运行记录失败': 'Failed to load simulation runs',
  '已选择 {n} 个运行': '{n} runs selected',
  '请至少选择两个运行进行对比': 'Select at least two runs to compare',
  '对比失败': 'Comparison failed',
  '提交仿真运行失败': 'Failed to submit simulation run',

  // Validation dialog
  '方案校验': 'Scenario Validation',
  '方案校验通过': 'Validation passed',
  '方案校验未通过': 'Validation failed',
  '校验请求失败': 'Validation request failed',
  'Schema 版本': 'Schema Version',
  '错误 {errors} / 警告 {warnings} / 信息 {infos}': 'Errors: {errors} / Warnings: {warnings} / Info: {infos}',
  '违规项': 'Violations',
  '违规项（{n}）': 'Violations ({n})',
  '违规明细': 'Violation Details',
  '规则编码': 'Rule Code',
  '关联实体': 'Entity IDs',
  '问题描述': 'Message',
  '修复建议': 'Fix Hint',
  '未发现违规项': 'No violations found',
  '信息': 'Info',

  // JSON viewer
  '方案 JSON': 'Scenario JSON',
  '加载方案 JSON 失败': 'Failed to load scenario JSON',
  '复制 JSON': 'Copy JSON',
  '已复制 JSON': 'JSON copied',

  // Run result dialog
  '仿真结果': 'Simulation Result',
  'KPI 指标': 'KPI Metrics',
  '暂无 KPI 数据': 'No KPI data',
  '事件日志引用': 'Event Log Refs',

  // Snapshots dialog
  '场景快照': 'Scenario Snapshots',
  '快照标签': 'Snapshot Label',
  '请输入快照标签': 'Enter a snapshot label',
  '创建快照': 'Create Snapshot',
  '快照 ID': 'Snapshot ID',
  '标签': 'Label',
  '暂无快照': 'No snapshots yet',
  '加载快照失败': 'Failed to load snapshots',
  '快照创建成功': 'Snapshot created',
  '快照创建失败': 'Failed to create snapshot',

  // JSON import dialog
  '导入方案 JSON': 'Import Scenario JSON',
  '粘贴方案 JSON，或选择 .json 文件': 'Paste scenario JSON or choose a .json file',
  '选择 .json 文件': 'Choose .json file',
  '请输入方案 JSON': 'Enter scenario JSON',
  '方案 JSON 必须是对象': 'Scenario JSON must be an object',
  'JSON 格式错误：{message}': 'Invalid JSON: {message}',
  '方案已导入：{id}': 'Scenario imported: {id}',
  '导入失败': 'Import failed',
  '导入': 'Import',
  '文件读取失败': 'Failed to read the file',

  // AI generation dialog
  'AI 方案生成': 'AI Scenario Generation',
  '描述产能目标、瓶颈或优化方向，AI 将生成多个候选方案并自动仿真评估':
    'Describe capacity goals, bottlenecks or improvement directions. AI will generate candidate scenarios and evaluate them with simulation.',
  '生成目标': 'Generation Goal',
  '请输入生成目标': 'Enter a generation goal',
  '如：在两周内将日产能提升 20%，并降低瓶颈工位等待时间':
    'e.g. Increase daily output by 20% within two weeks and reduce waiting at the bottleneck station',
  '基准方案（可选）': 'Base Scenario (optional)',
  '不使用基准方案': 'No base scenario',
  '候选数量': 'Variants',
  '生成后保存快照': 'Save snapshots after generation',
  '开始生成': 'Generate',
  '生成中，请稍候...': 'Generating, please wait...',
  'AI 生成结果': 'AI Generation Result',
  '推荐方案': 'Recommended Scenario',
  '编排运行 ID': 'Orchestrator Run ID',
  '追踪引用': 'Trace Ref',
  '候选方案': 'Candidate Scenarios',
  '候选方案（{n}）': 'Candidate Scenarios ({n})',
  '暂无候选方案': 'No candidate scenarios',
  '推荐': 'Recommended',
  '通过校验': 'Valid',
  '未通过校验': 'Invalid',
  '排名': 'Rank',
  '评分': 'Score',
  '生成失败': 'Generation failed',
  '生成完成：共 {n} 个候选方案': 'Generated {n} candidate scenarios',
  '审批状态': 'Approval Status',
  '已批准': 'Approved',
  '未批准': 'Not Approved',
  '批准': 'Approve',
  '批准人': 'Approved By',
  '批准时间': 'Approved At',
  '批准运行': 'Approve Run',
  '确认批准': 'Approve',
  '确认批准编排运行 {runId}？批准后将记录审批人与批准时间。':
    'Approve orchestrator run {runId}? The approver and approval time will be recorded.',
  '方案运行已批准': 'Orchestrator run approved',
  '批准失败': 'Approval failed',

  // Comparison dialog
  '方案对比': 'Run Comparison',
  '基准': 'Base',
  '基准值': 'Base Value',
  '较基准变化': 'Delta vs Base',
  '对比数据为空': 'No comparison data',
  'KPI 对比': 'KPI Comparison',
  '工位利用率对比': 'Station Utilization Comparison',

  // Known KPI labels (unknown keys are rendered verbatim)
  '吞吐量': 'Throughput',
  '在制品': 'WIP',
  '周期时间': 'Cycle Time',
  '交付周期': 'Lead Time',
  '准时交付率': 'On-time Delivery',
  '延误时间': 'Tardiness',
  '完工时间': 'Makespan',
  '瓶颈工位': 'Bottleneck Station',
} as Record<string, string>
