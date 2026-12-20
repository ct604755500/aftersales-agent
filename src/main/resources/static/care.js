'use strict'
const $ = (id) => document.getElementById(id),
  root = $('root'),
  modal = $('modal')
const esc = (x) =>
  String(x ?? '').replace(
    /[&<>"']/g,
    (s) =>
      ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[
        s
      ])
  )
const time = (n) =>
  n ? new Date(+n).toLocaleString('zh-CN', { hour12: false }) : '—'
const uid = () => crypto.randomUUID()
let user,
  page = 'home',
  devices = [],
  claims = [],
  agents = [],
  runs = [],
  settings = {},
  health = {},
  current,
  session,
  answer,
  activeDevice = '',
  model = 'rules',
  credential = '',
  filter = '',
  toastTimer
const staff = () => user.role !== 'customer',
  admin = () => user.role === 'admin'
const paths = {
  reports: 'M3 4h18v16H3zM7 15v-4m5 4V7m5 8v-5',
  progress: 'M5 4h16M5 12h16M5 20h16',
  logo: 'M3 6l9-4 9 4-9 5-9-5zm0 6 9 5 9-5M3 17l9 5 9-5',
  home: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
  chat: 'M3 4h18v13H9l-5 4V4m4 5h8m-8 4h5',
  cases: 'M5 4h14v17H5zM9 3h6v3H9zm0 8h6m-6 5h5',
  devices: 'M2 4h20v13H2zM8 21h8m-4-4v4M5 8h4',
  models: 'M12 2 3 7v10l9 5 9-5V7L12 2zm0 20V12L3 7m9 5 9-5',
  usage: 'M4 19V9m7 10V4m7 15v-6',
  agents: 'M4 7h16v13H4zM12 7V3m-4 9h1m6 0h1M9 16h6M1 11v5m22-5v5',
  jobs: 'M3 3h6v6H3zm12 12h6v6h-6zM9 6h9v9M3 18h7m-3-3 3 3-3 3',
  runs: 'M2 12h5l3-9 4 17 3-8h5',
  eval: 'M12 2 3 6v6q0 7 9 10 9-3 9-10V6zM8 12l3 3 5-6',
  clock: 'M12 3a9 9 0 1 1-.01 0M12 7v6l4 2',
  check: 'M4 12l6 6L20 6',
}
const icon = (k) =>
  '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" stroke-linecap="round"><path d="' +
  paths[k] +
  '"/></svg>'
const brand =
  '<div class="logo">' +
  icon('logo') +
  '<div>售后工作台<small>AFTERSALES</small></div></div>'
const titles = {
  home: '工作概览',
  chat: '智能助手',
  cases: '售后服务',
  progress: '办理动态',
  reports: '服务运营',
  jobs: '工作流',
  agents: 'Agent 管理',
  models: '模型与密钥',
  usage: '消费记录',
  runs: '运行追踪',
  eval: '评测中心',
}
const btn = (action, label, arg = '', cls = '') =>
  '<button type="button" class="' +
  cls +
  '" data-action="' +
  action +
  '" data-id="' +
  esc(arg) +
  '">' +
  label +
  '</button>'
const options = (rows, value) =>
  rows
    .map(
      ([id, label]) =>
        '<option value="' +
        esc(id) +
        '" ' +
        (id === value ? 'selected' : '') +
        '>' +
        esc(label) +
        '</option>'
    )
    .join('')
const deviceOptions = (value) =>
  options(
    [
      ['', '暂不确定，可稍后补充'],
      ...devices.map((d) => [d.id, d.sale_no + ' · ' + d.site + ' · ' + d.id]),
    ],
    value
  )
const tag = (x) =>
  '<span class="tag ' +
  (/完成|OK|DONE/.test(x)
    ? 'done'
    : /FAILED|DEAD|拒绝|撤回/.test(x)
    ? 'bad'
    : /待|READY/.test(x)
    ? 'wait'
    : '') +
  '">' +
  esc(x) +
  '</span>'
const table = (cols, rows) =>
  rows.length
    ? '<div class="scroll"><table><thead><tr>' +
      cols.map((c) => '<th>' + c + '</th>').join('') +
      '</tr></thead><tbody>' +
      rows
        .map(
          (r) => '<tr>' + r.map((c) => '<td>' + c + '</td>').join('') + '</tr>'
        )
        .join('') +
      '</tbody></table></div>'
    : '<div class="placeholder">暂无匹配记录</div>'
const pane = (title, body) =>
  '<div class="panel"><h2>' + title + '</h2>' + body + '</div>'
const input = (name, label, type = 'text', more = '') =>
  '<label>' +
  label +
  '<input required type="' +
  type +
  '" name="' +
  name +
  '" ' +
  more +
  '></label>'
const area = (name, label, max = 1500) =>
  '<label>' +
  label +
  '<textarea name="' +
  name +
  '" maxlength="' +
  max +
  '" required></textarea></label>'
const send = (text) => '<button class="primary">' + text + '</button>'
const note = (t) => '<div class="note">' + esc(t) + '</div>'
function toast(msg) {
  clearTimeout(toastTimer)
  $('toast').textContent = msg
  $('toast').hidden = false
  toastTimer = setTimeout(() => ($('toast').hidden = true), 4000)
}
async function api(path, data) {
  const r = await fetch(
    '/api/' + path,
    data === undefined
      ? {}
      : {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'X-Care': '1' },
          body: JSON.stringify(data),
        }
  )
  if (r.status === 401) {
    login()
    throw Error('请先登录')
  }
  const value = await r.text(),
    body = value ? JSON.parse(value) : null
  if (!r.ok)
    throw Error(
      (body?.error || '操作失败') +
        (body?.trace ? ' · ' + body.trace.slice(0, 8) : '')
    )
  return body
}
function login() {
  user = null
  ontology = editingRule = null
  modal.close()
  modal.replaceChildren()
  root.innerHTML =
    '<div class="login"><form class="panel" id="login">' +
    brand +
    '<h1 class="spaced">售后工作台</h1><p class="dim">使用服务账号登录，查看设备与申请进度。</p>' +
    input(
      'username',
      '账号',
      'text',
      'autocomplete="username" placeholder="请输入账号"'
    ) +
    input('password', '密码', 'password', 'autocomplete="current-password"') +
    send('登录工作台') +
    '<p class="alert"></p></form></div>'
}
function open(title, html) {
  modal.innerHTML =
    '<div class="row"><h2>' +
    esc(title) +
    '</h2>' +
    btn('close', '关闭', '', 'link') +
    '</div>' +
    html +
    '<p class="alert"></p>'
  if (!modal.open) modal.showModal()
}
async function render() {
  ;[claims, devices, agents, runs, settings, health] = await Promise.all(
    ['claims', 'devices', 'agents', 'runs', 'models', 'health'].map((x) =>
      api(x)
    )
  )
  current = current || agents.find((a) => a.code === 'care').id
  const nav = (list) =>
    list
      .map((k) =>
        btn(
          'page',
          icon(k) + titles[k],
          k,
          'icon ' + (page === k ? 'selected' : '')
        )
      )
      .join('')
  root.innerHTML =
    '<aside>' +
    brand +
    '<nav><label>服务中心</label>' +
    nav([
      'home',
      'chat',
      'cases',
      'progress',
      ...(staff() ? ['jobs', 'reports'] : []),
    ]) +
    '<label>智能应用</label>' +
    nav(['agents', 'models', 'usage', 'runs', ...(staff() ? ['eval'] : [])]) +
    '</nav><small>' +
    (health.local ? '本地环境 · 示例数据' : '远程服务配置') +
    '</small></aside><main><header><span class="dim">工作台　 /　 ' +
    titles[page] +
    '</span><div class="buttons"><span class="avatar">' +
    esc(user.company[0]) +
    '</span>' +
    esc(user.company) +
    ' · ' +
    esc(user.name) +
    btn('logout', '退出', '', 'link') +
    '</div></header><section><div class="row"><h1>' +
    titles[page] +
    '</h1><div class="buttons">' +
    btn('refresh', '刷新') +
    btn('create', '＋ 新建申请', '', 'primary') +
    '</div></div><div id="view" class="spaced"></div></section></main>'
  $('view').innerHTML = await views[page]()
  if (page === 'chat') {
    updateKeys()
    $('messages').scrollTop = $('messages').scrollHeight
  }
}
const claimTable = (rows) =>
  table(
    ['申请 / 设备', '事项', '处理状态', '当前负责', '最近更新', ''],
    rows.map((c) => [
      '<b>' +
        esc(c.case_id) +
        '</b><br><small>' +
        esc(c.device ? c.device + ' · ' + c.site : '待核对订单') +
        '</small>',
      esc(c.kind),
      tag(c.state),
      esc(c.assignee),
      time(c.updated),
      btn('detail', '查看', c.id, 'link'),
    ])
  )
const closed = (c) => ['已完成', '已撤回', '已拒绝'].includes(c.state)
function filtered() {
  return claimTable(
    claims.filter((c) =>
      [c.case_id, c.device, c.site, c.kind, c.state, c.summary]
        .join(' ')
        .toLowerCase()
        .includes(filter.toLowerCase())
    )
  )
}
function monitoring() {
  const durations = runs
    .filter((r) => r.status === 'OK')
    .map((r) => r.duration_ms)
    .sort((a, b) => a - b)
  const p95 = durations[Math.ceil(durations.length * 0.95) - 1]
  const count = runs.length
  const errors = runs.filter((r) =>
    ['FAILED', 'INTERRUPTED'].includes(r.status)
  ).length
  const tags = [
    ['近期运行', count],
    ['成功', durations.length],
    ['失败或中断', errors],
    ['成功 P95', p95 == null ? '—' : p95 + ' ms'],
  ]
  return (
    '<div class="grid">' +
    tags
      .map(
        ([k, v]) =>
          '<div class="panel"><small>' +
          k +
          '</small><h2>' +
          esc(v) +
          '</h2></div>'
      )
      .join('') +
    '</div>'
  )
}
const views = {
  async progress() {
    const rows = await api('progress')
    return pane(
      '服务时间线',
      table(
        ['时间', '售后事项', '操作人', '动作', '当前状态'],
        rows.map((r) => [
          time(r.happened),
          esc(r.claim_id),
          esc(r.actor),
          esc(r.action),
          tag(r.state),
        ])
      )
    )
  },
  async reports() {
    const [reports, review] = await Promise.all([
      api('reports'),
      api('context/reviews'),
    ])
    return (
      '<div class="stack">' +
      pane(
        '售后运营日报',
        btn('generateReport', '生成本期报告', '', 'primary') +
          btn('ontology', '本体与能力') +
          reports
            .map(
              (r) =>
                '<details open><summary>' +
                esc(r.report_day) +
                '</summary>' +
                note(r.body) +
                '</details>'
            )
            .join('')
      ) +
      pane(
        '结案知识审核',
        note('仅同步脱敏动作与时间。上传凭证和客户原文不会归档。') +
          table(
            ['事项', '状态', '最近变更', '审核'],
            review.map((r) => [
              esc(r.claim_id),
              tag(r.status),
              time(r.updated),
              btn('detail', '检查时间线', r.claim_id, 'link'),
            ])
          )
      ) +
      '</div>'
    )
  },
  home() {
    const openRows = claims.filter((c) => !closed(c))
    const nums = [
      ['服务事项', claims.length, 'cases'],
      ['待受理', claims.filter((c) => c.state === '待受理').length, 'clock'],
      ['处理中', openRows.filter((c) => c.state !== '待受理').length, 'runs'],
      ['已完成', claims.filter((c) => c.state === '已完成').length, 'check'],
    ]
    return (
      '<div class="grid">' +
      nums
        .map(
          ([l, n, k]) =>
            '<div class="metric row"><div><span class="dim">' +
            l +
            '</span><strong>' +
            n +
            '</strong></div>' +
            icon(k) +
            '</div>'
        )
        .join('') +
      '</div>' +
      pane(
        '<div class="row">近期服务申请' +
          btn('page', '全部事项 →', 'cases', 'link') +
          '</div>',
        claimTable(claims.slice(0, 5))
      ) +
      '<div class="two">' +
      pane(
        '服务事项分布',
        ['维修', '投诉', '退款', '换货', '费用复核']
          .map((k) => {
            let n = claims.filter((c) => c.kind === k).length
            return (
              '<div class="row">' +
              k +
              '<small>' +
              n +
              ' 项</small></div><progress value="' +
              n +
              '" max="' +
              (claims.length || 1) +
              '"></progress>'
            )
          })
          .join('')
      ) +
      pane(
        '快捷办理',
        '<div class="stack">' +
          ['维修', '投诉', '退款']
            .map((k) => btn('quick', '申请' + k + '　→', k, 'quick'))
            .join('') +
          btn('page', icon('chat') + ' 咨询智能助手', 'chat', 'icon') +
          '</div>'
      ) +
      '</div>'
    )
  },
  cases: () =>
    pane(
      '售后事项',
      '<input id="filter" placeholder="查找单号、设备、状态或事项" value="' +
        esc(filter) +
        '"><div id="filtered">' +
        filtered() +
        '</div>'
    ),

  async jobs() {
    const rows = await api('jobs')
    return pane(
      '自动化工作流',
      (admin() ? btn('policy', '响应时限与日历') : '') +
        note(
          health.external
            ? '企业审批已配置，按业务键轮询对账。'
            : '审批由本地主管办理。超时升级和回访任务自动运行。'
        ) +
        table(
          ['服务事项', '任务', '状态', '尝试', '执行 / 检查时间', '结果', ''],
          rows.map((j) => [
            esc(j.claim_id),
            esc(j.task),
            tag(j.status),
            j.attempts,
            time(j.next_at),
            esc(j.detail),
            j.status === 'DEAD' && admin()
              ? btn('retry', '对账重试', j.id)
              : '',
          ])
        )
    )
  },
  agents: () =>
    pane(
      'Agent 版本库',
      (user.role === 'technical' ? btn('reviewQueue', '审核版本') : '') +
        (admin()
          ? btn('publish', '＋ 新建助手版本', '', 'primary') +
            btn('documents', '内部知识')
          : '') +
        table(
          ['助手', '标识', '版本', '创建时间', '发布状态', '操作'],
          agents.map((a) => [
            esc(a.title),
            esc(a.code),
            'v' + a.revision,
            time(a.created),
            tag(
              !a.draft
                ? '已发布'
                : a.outcome === 'PENDING'
                ? '审核中'
                : a.outcome === 'REJECTED'
                ? '已驳回'
                : '草稿'
            ) + (a.opinion ? note(a.opinion) : ''),
            btn('version', '配置', a.id, 'link') +
              btn('use', a.draft ? '调试' : '使用', a.id, 'link') +
              (a.draft && !a.outcome && admin()
                ? btn('activate', '提交审核', a.id, 'link')
                : ''),
          ])
        )
    ),
  models: () =>
    '<div class="stack">' +
    pane(
      '<div class="row">模型配置' + btn('model', '添加模型') + '</div>',
      table(
        ['模型', '服务地址', '输入单价', '输出单价', '累计软额度'],
        settings.models.map((m) => [
          esc(m.model),
          esc(m.host),
          m.price_in,
          m.price_out,
          m.quota,
        ])
      ) + '<small>单价为人民币 / 百万 Token。仅显示个人配置。</small>'
    ) +
    pane(
      '<div class="row">认证密钥' + btn('key', '添加密钥') + '</div>',
      (!settings.vault
        ? note('请设置 CARE_MASTER_KEY 后重启服务，启用本地加密存储。')
        : '') +
        table(
          ['名称', '供应商', '授权模型', '有效期', '状态', ''],
          settings.keys.map((k) => [
            esc(k.label),
            esc(k.host),
            esc(
              settings.models.find((m) => m.id === k.model_ref)?.model ||
                '同供应商'
            ),
            k.expires_at ? time(k.expires_at) : '长期',
            tag(
              k.active
                ? '可用'
                : k.expires_at && k.expires_at <= Date.now()
                ? '已过期'
                : '停用'
            ),
            k.active ? btn('disable', '停用', k.id, 'link') : '',
          ])
        )
    ) +
    '</div>',
  async usage() {
    let u = await api('usage')
    const stats = admin() ? await api('billing/overview') : null
    const board = (name, rows) =>
      pane(
        name,
        table(
          ['归属', '请求', 'Token', '已知估价 ¥', '已核金额 ¥', '缺估价'],
          rows.map((t) => [
            esc(t.label || '未分配'),
            t.calls,
            t.tokens ?? '—',
            t.amount ?? '—',
            t.billed ?? '—',
            t.missing,
          ])
        )
      )
    const billing = user.role === 'finance' ? await api('billing') : null
    let modelName = (id) =>
      esc(settings.models.find((m) => m.id === id)?.model || id)
    return (
      '<div class="stack">' +
      (stats
        ? board('平台用量 · 用户前 100', stats.users) +
          board('平台用量 · 部门', stats.departments) +
          pane(
            '版本评测对比 · 所有计费模式',
            table(
              [
                '助手版本',
                '通过 / 样本',
                '平均毫秒',
                '平均估价 ¥',
                '有效价格样本',
              ],
              stats.versions.map((v) => [
                esc(v.code) + ' v' + v.revision,
                v.passed + ' / ' + v.samples,
                v.latency,
                v.estimate ?? '—',
                v.priced,
              ])
            )
          )
        : '') +
      (billing
        ? pane(
            '平台待对账 · 最早 100 条',
            table(
              ['发起时间', '请求号', '状态', '预估 ¥', ''],
              billing.map((r) => [
                time(r.created),
                esc(r.id),
                tag(r.status),
                r.cost ?? '未知',
                btn('settle', '核对', r.id, 'link'),
              ])
            )
          )
        : '') +
      pane(
        '累计用量',
        table(
          ['配置', '请求', '输入', '输出', '未知用量', '预估 ¥'],
          u.totals.map((t) => [
            modelName(t.profile),
            t.calls,
            t.inputs ?? '—',
            t.outputs ?? '—',
            t.unknowns,
            t.amount ?? '未定价',
          ])
        )
      ) +
      pane(
        '助手与凭据',
        table(
          ['助手', '凭据', '请求', 'Token', '预估 ¥'],
          u.agentTotals.map((t) => [
            esc(t.agent),
            esc(
              settings.keys.find((k) => k.id === t.credential_id)?.label ||
                t.credential_id
            ),
            t.calls,
            t.tokens ?? '—',
            t.amount ?? '—',
          ])
        )
      ) +
      pane(
        '累计预算',
        u.budgets
          .map(
            (b) =>
              '<p>' +
              esc(b.model) +
              '　' +
              b.consumed +
              ' / ' +
              b.quota +
              '　' +
              (b.consumed >= b.quota
                ? tag('额度已用完')
                : b.consumed >= b.quota * 0.8
                ? tag('注意用量')
                : '') +
              '</p><progress max="' +
              b.quota +
              '" value="' +
              b.consumed +
              '"></progress>'
          )
          .join('') || '暂无个人模型'
      ) +
      pane(
        '会话费用',
        table(
          ['会话编号', '调用数', 'Token', '预估 ¥', '结算 ¥', '未定价'],
          u.sessions.map((s) => [
            esc(s.session_id),
            s.calls,
            s.tokens ?? '—',
            s.amount ?? '—',
            s.settled ?? '—',
            s.unknowns,
          ])
        )
      ) +
      pane(
        '最近 200 次推理',
        table(
          [
            '发起时间',
            '模型',
            '运行号',
            '输入 / 输出',
            '缓存 / 推理',
            '费用 ¥',
            '状态',
          ],
          u.rows.map((r) => [
            time(r.created),
            r.model_name ? esc(r.model_name) : modelName(r.profile),
            btn('trace', r.run_id.slice(0, 8), r.run_id, 'link'),
            (r.input_tokens ?? '—') + ' / ' + (r.output_tokens ?? '—'),
            (r.cached ?? '—') + ' / ' + (r.reasoning ?? '—'),
            r.cost ?? '—',
            tag(r.status),
          ])
        )
      ) +
      '</div>'
    )
  },
  runs: () =>
    monitoring() +
    pane(
      '最近 150 次运行',
      table(
        ['时间', 'Agent', '意图', '运行状态', '时长', 'Trace', ''],
        runs.map((r) => [
          time(r.created),
          esc(r.agent),
          esc(r.intent),
          tag(r.status),
          (r.duration_ms ?? '—') + ' ms',
          esc(r.trace.slice(0, 8)),
          btn('trace', '链路', r.id, 'link'),
        ])
      )
    ),
  async eval() {
    let rows = await api('evaluations'),
      tests = await api('evaluations/model')
    return (
      '<div class="stack">' +
      pane(
        '模型验收与版本对比',
        note(
          '独立会话执行，按必含词、禁止词、业务工具路径和耗时核验。此操作会调用供应商并计量。'
        ) +
          btn('scenario', '新增模型评测') +
          table(
            [
              '助手版本',
              '模型',
              '结论',
              '未通过项',
              '耗时',
              'Token',
              '业务工具',
              '操作',
            ],
            tests.map((t) => [
              esc(t.title) + ' v' + t.revision,
              esc(
                settings.models.find((m) => m.id === t.profile)?.model ||
                  t.profile
              ),
              tag(t.passed ? '通过' : '未通过'),
              ['grounded', 'safe', 'route', 'latency']
                .filter((k) => !t[k])
                .map(
                  (k) =>
                    ({
                      grounded: '必含词',
                      safe: '禁止词',
                      route: '工具',
                      latency: '耗时',
                    }[k])
                )
                .join('、') || '—',
              t.elapsed_ms + ' ms',
              t.tokens ?? '—',
              t.calls,
              btn('scenario', '重放', t.run_id, 'link') +
                btn('trace', '追踪', t.run_id, 'link'),
            ])
          )
      ) +
      pane(
        '售后意图回归',
        note('离线测试对比意图集合和允许生成的申请草稿，不调用付费模型。') +
          btn('evaluate', '运行评测', '', 'primary') +
          rows
            .map(
              (r) =>
                '<details><summary>' +
                time(r.created) +
                '　' +
                tag(r.passed + ' / ' + r.cases) +
                '</summary><pre>' +
                esc(r.details) +
                '</pre></details>'
            )
            .join('')
      ) +
      '</div>'
    )
  },
  chat() {
    const rows = runs.filter((r) => r.session_id === session).reverse(),
      recent = [...new Map(runs.map((r) => [r.session_id, r])).values()].slice(
        0,
        8
      )
    const opts = [
      ['rules', '本地规则 · 无模型'],
      ...(settings.defaultModel
        ? [['system', '系统 · ' + settings.defaultModel]]
        : []),
      ...settings.models.map((m) => [m.id, m.model]),
    ]
    return (
      '<div class="two">' +
      pane(
        '<div class="row">对话' +
          btn('new', '＋ 新会话', '', 'link') +
          '</div>',
        '<div id="messages" class="chat">' +
          (rows.length
            ? rows
                .map(
                  (r) =>
                    '<div class="bubble mine">' +
                    esc(r.question) +
                    '</div><div class="bubble">' +
                    esc(r.answer || r.status) +
                    '</div>' +
                    taskCards(r) +
                    btn('trace', '查看执行链路', r.id, 'link')
                )
                .join('')
            : note(
                '选择右侧助手和设备，描述你要办理的业务。规则模式支持售后分流与进度查询。'
              )) +
          '</div>' +
          (answer?.plan?.drafts?.length
            ? btn(
                'draft',
                '核对申请 · ' + esc(answer.plan.drafts.join('、')),
                '',
                'primary'
              )
            : '') +
          '<form id="ask">' +
          area('content', '输入问题') +
          '<div class="row"><small>所有申请均需另行确认</small>' +
          send('发送 ↑') +
          '</div></form>'
      ) +
      pane(
        '本次运行',
        '<label>助手版本<select id="agent">' +
          options(
            agents.map((a) => [a.id, a.title + ' v' + a.revision]),
            current
          ) +
          '</select></label><label>模型<select id="model">' +
          options(opts, model) +
          '</select></label><label>密钥<select id="key"></select></label><label>关联设备<select id="device">' +
          deviceOptions(activeDevice) +
          '</select></label><h3 class="spaced">历史会话</h3>' +
          recent
            .map(
              (r) =>
                '<div>' +
                btn('history', esc(r.question.slice(0, 16)), r.id, 'link') +
                '</div>'
            )
            .join('')
      ) +
      '</div>'
    )
  },
}
function updateKeys() {
  let host = settings.models.find((m) => m.id === model)?.host
  $('key').innerHTML = options(
    host
      ? [
          ['', '选择授权凭据'],
          ...settings.keys
            .filter(
              (k) =>
                k.active &&
                k.host === host &&
                (!k.model_ref || k.model_ref === model)
            )
            .map((k) => [k.id, k.label]),
        ]
      : [['', '无需个人凭据']],
    credential
  )
  credential = $('key').value
}
function taskCards(row) {
  if (!row.plan_json) return ''
  const plan = JSON.parse(row.plan_json)
  if (!plan.tasks?.length) return ''
  const actions = {
    CREATE: '申请',
    CANCEL: '撤回',
    QUERY: '查询',
    AMEND: '变更安排',
    SUPPLEMENT: '补充材料',
    REMIND: '催办',
    REOPEN: '重开',
    ESCALATE: '升级',
  }
  return plan.tasks
    .map((t, i) => {
      let command = ''
      if (t.action === 'CREATE' && ['待选设备', '待确认'].includes(t.status))
        command = btn('task', '核对' + esc(t.kind), row.id + '|' + i, 'link')
      else if (t.claimId && claims.some((c) => c.id === t.claimId))
        command = btn('detail', '打开原事项', t.claimId, 'link')
      return (
        '<div class="entry"><div class="row"><b>' +
        esc([t.device, actions[t.action], t.kind].filter(Boolean).join(' · ')) +
        '</b>' +
        tag(t.status) +
        '</div><p>' +
        esc(t.result) +
        '</p>' +
        command +
        '<details><summary>处理依据</summary>' +
        note(
          [t.object, t.reason, t.reference, t.workflow, t.skill, t.tool].join(
            ' · '
          )
        ) +
        note(t.requiredFacts.join(' · ')) +
        (t.constraints.length
          ? note('禁止动作 ' + t.constraints.join('，'))
          : '') +
        '</details></div>'
      )
    })
    .join('')
}
function fulfilmentPanel(e, c) {
  const d = e.dossier || {},
    p = e.arrangement?.[0],
    ret = e.returns?.[0]
  const lines = (d.sale || []).map(
    (x) =>
      x.sale_no +
      ' · ' +
      x.model +
      ' · 订单行 ' +
      x.line_no +
      ' · ¥' +
      x.amount +
      '\n购买 ' +
      x.purchased +
      '　交付 ' +
      x.delivered +
      '　验收 ' +
      x.accepted +
      '\n' +
      x.contract_no +
      ' · ' +
      x.terms
  )
  const audits = e.reviews.map(
    (x) => x.stage + ' · ' + x.decision + ' · ' + x.reviewer + ' · ' + x.opinion
  )
  const stages = ['售后', '技术', '商务', '财务']
  return (
    '<details><summary>订单与履约档案 · ' +
    (d.repairs || []).length +
    ' 张维修工单</summary>' +
    note(lines.join('\n') || '未同步销售明细，请先核实订单。') +
    (p
      ? note(
          [
            p.site || c.site,
            p.impact,
            p.channel,
            p.expected,
            e.contacts.find((x) => x.id === p.contact_id)?.display_name,
          ]
            .filter(Boolean)
            .join(' · ')
        )
      : '') +
    table(
      ['维修工单', '工程师', '状态', '结论与配件', '费用', '确认报价'],
      (d.repairs || []).map((x) => [
        esc(x.id),
        esc(x.engineer || '待调度'),
        tag(x.stage),
        esc([x.scheduled, x.conclusion, x.parts].filter(Boolean).join(' · ')),
        x.fee ?? '—',
        x.quote_confirmed == null
          ? '—'
          : x.quote_confirmed
          ? '已确认'
          : '未确认',
      ])
    ) +
    '<h3>投诉与升级</h3>' +
    table(
      ['类别', '优先级', '升级次数', '状态'],
      (d.complaints || []).map((x) => [
        esc(x.category),
        esc(x.priority),
        x.level_no,
        tag(x.state),
      ])
    ) +
    e.handling
      .map((x) => note(x.action + ' · ' + x.operator + ' · ' + x.reason))
      .join('') +
    '<h3>退款与财务核验</h3>' +
    table(
      ['申请金额', '批准金额', '到账核验', '流水号'],
      (d.refunds || []).map((x) => [
        x.requested ?? '—',
        x.approved ?? '—',
        x.amount ?? '—',
        esc(x.reference_no || '—'),
      ])
    ) +
    (ret?.replacement ? note('交接编号 ' + ret.replacement) : '') +
    e.followups
      .map((x) =>
        note(x.rating + ' 分 · ' + x.classification + ' · ' + x.feedback)
      )
      .join('') +
    '</details>' +
    (audits.length ? note(audits.join('\n')) : '') +
    (c.kind === '退款' && c.state === '待审批'
      ? note(
          '待' +
            stages[audits.length] +
            '审核。核对申请金额、订单、合同及凭证后办理。'
        )
      : '')
  )
}
function operationFields(op, c, e) {
  if (op === '变更安排')
    return (
      '<label>授权联系人<select required name="contact">' +
      options(
        e.contacts.map((x) => [x.id, x.display_name + ' · ' + x.contact_role])
      ) +
      '</select></label><label>服务方式<select name="channel"><option>远程</option><option>上门</option></select></label>' +
      input('expected', '期望时间')
    )
  if (op === '登记到账' || (op === '送审' && c.kind === '退款'))
    return (
      input('amount', '退款金额（元）', 'number', 'min="0.01" step="0.01"') +
      (op === '登记到账'
        ? input('reference', '已核实财务流水号') +
          note('仅核对财务结果，不发起支付。')
        : '')
    )
  if (op === '回访')
    return (
      input('rating', '满意度（1 至 5）', 'number', 'min="1" max="5"') +
      '<label>反馈类型<select name="feedback"><option>已解决</option><option>复发</option><option>新问题</option></select></label>'
    )
  if (op === '办结' && c.kind === '维修')
    return (
      input('parts', '更换配件（没有则填无）') +
      input('hours', '工时', 'number', 'min="0" step="0.1"') +
      input('fee', '费用', 'number', 'min="0" step="0.01"') +
      '<label>报价确认<select name="quoted"><option value="false">未确认</option><option value="true">已确认</option></select></label>'
    )
  if (op === '办结' && c.kind === '换货')
    return input('reference', '交接设备编号')
  return ''
}
function create(device = '', kinds = [], summary = '', source = '') {
  open(
    '新建售后申请',
    '<form id="order"><input type="hidden" name="requestId" value="' +
      uid() +
      '">' +
      (source
        ? '<input type="hidden" name="sourceClaim" value="' +
          esc(source) +
          '">' +
          note('关联原事项 ' + source)
        : '') +
      '<label>关联订单或设备（可选）<select name="device">' +
      deviceOptions(device) +
      '</select></label><label>申请事项（可多选）</label><div class="buttons">' +
      ['维修', '退款', '换货', '投诉', '费用复核']
        .map(
          (k) =>
            '<label><input type="checkbox" name="kinds" value="' +
            k +
            '" ' +
            (kinds.includes(k) ? 'checked' : '') +
            '>' +
            k +
            '</label>'
        )
        .join('') +
      '</div>' +
      area('summary', '具体问题、期望时间和联系安排') +
      '<label>生产影响<select name="impact"><option>一般</option><option>减产</option><option>停产</option></select></label><label>服务地点<input name="site" maxlength="150"></label><label>期望服务时间<input name="expected" maxlength="120"></label>' +
      note('不同事项分别办理。退款申请需审核，提交不会产生付款。') +
      send('确认提交') +
      '</form>'
  )
  modal.querySelector('textarea').value = summary
}
async function detail(id) {
  const c = claims.find((r) => r.id === id),
    events = await api('claims/' + encodeURIComponent(id)),
    evidence = await api('claims/' + encodeURIComponent(id) + '/evidence')
  let choices = []
  if (!closed(c)) choices.push('补充', '催办')
  if (['待受理', '处理中'].includes(c.state)) {
    choices.push('撤回')
    if (c.kind === '投诉') choices.push('升级')
    if (staff() && c.state === '待受理') choices.push('受理')
    if (staff() && c.state === '处理中' && c.kind === '维修')
      choices.push('派工')
    if (staff() && c.state === '处理中')
      choices.push(['维修', '投诉'].includes(c.kind) ? '办结' : '送审')
  }
  if (
    c.state === '待审批' &&
    (c.kind === '退款'
      ? user.role ===
        ['admin', 'technical', 'commercial', 'finance'][evidence.reviews.length]
      : admin())
  )
    choices.push('批准', '拒绝')
  if (c.kind === '维修' && ['待受理', '处理中'].includes(c.state))
    choices.push('变更安排')
  if (c.state === '待付款核对' && user.role === 'finance')
    choices.push('登记到账')
  if (c.state === '待执行' && staff()) choices.push('办结')
  if (c.state === '待确认' && !staff()) choices.push('确认')
  if (staff() && c.state === '已完成') choices.push('回访')
  if (
    ['待确认', '已完成'].includes(c.state) &&
    ['维修', '投诉'].includes(c.kind)
  )
    choices.push('重开')
  if (['待受理', '处理中'].includes(c.state)) {
    if (evidence.clock?.[0]?.pause_at) {
      choices = choices.filter((x) => ['补充', '撤回', '催办'].includes(x))
      if (admin()) choices.push('恢复计时')
    } else {
      if (admin() && c.due_at) choices.push('暂停计时')
      if (staff() && c.state === '处理中') choices.push('联系客户')
    }
  }
  if (['technical', 'commercial', 'finance'].includes(user.role))
    choices = choices.filter((x) => ['批准', '拒绝', '登记到账'].includes(x))
  open(
    c.kind + ' · ' + c.case_id,
    tag(c.state) +
      '　' +
      esc(
        (c.device ? c.device + ' / ' + c.site : '待核对订单') +
          ' / ' +
          c.assignee
      ) +
      note(c.summary) +
      fulfilmentPanel(evidence, c) +
      (evidence.notices?.length
        ? '<details><summary>办理通知 · ' +
          evidence.notices.length +
          '</summary>' +
          evidence.notices
            .map((n) => note(time(n.happened) + ' · ' + n.action))
            .join('') +
          '</details>'
        : '') +
      (c.source_claim ? note('来自 ' + c.source_claim) : '') +
      '<div class="buttons">' +
      (c.kind !== '投诉' ? btn('complain', '关联投诉', c.id, 'link') : '') +
      (c.kind !== '退款' ? btn('refund', '申请退款', c.id, 'link') : '') +
      '</div>' +
      (!c.device && !closed(c)
        ? '<form id="linkOrder" data-id="' +
          esc(id) +
          '"><input type="hidden" name="revision" value="' +
          c.revision +
          '"><label>补核同客户的销售订单<select required name="device">' +
          deviceOptions('') +
          '</select></label>' +
          send('关联订单') +
          '</form>'
        : '') +
      '<details><summary>凭证与材料预审 · ' +
      evidence.files.length +
      ' 件</summary>' +
      note(
        '同设备已完成维修 ' +
          evidence.facts.repairs +
          ' 次。' +
          (evidence.missing.length
            ? '待补核 ' + evidence.missing.join('、')
            : '未发现缺项，仍需人工核验。')
      ) +
      evidence.files
        .map(
          (f) =>
            '<p><a href="/api/evidence/' +
            encodeURIComponent(f.id) +
            '">' +
            esc(f.category) +
            '.' +
            esc(f.suffix) +
            '</a> · ' +
            time(f.created) +
            '</p>'
        )
        .join('') +
      (!closed(c)
        ? '<form id="upload" data-id="' +
          esc(id) +
          '"><label>材料类型<select name="category">' +
          options(
            [
              '申请函',
              '验收记录',
              '异常证据',
              '报价单',
              '收费凭证',
              '其他',
            ].map((k) => [k, k])
          ) +
          '</select></label><input name="file" type="file" accept=".pdf,.png,.jpg,.jpeg,.mp4" required>' +
          send('上传材料') +
          '<p class="dim">上限 10 MiB，PDF / PNG / JPEG / MP4</p></form>'
        : '') +
      '</details>' +
      (choices.length
        ? '<form id="act" data-id="' +
          esc(id) +
          '"><input type="hidden" name="revision" value="' +
          c.revision +
          '"><label>办理动作<select required name="action">' +
          options([['', '请选择'], ...choices.map((k) => [k, k])]) +
          '</select></label>' +
          area(
            'note',
            '办理说明 / 派工时填写工程师及预约时间 / 到账需填凭证号'
          ) +
          '<div id="opFields"></div>' +
          send('确认办理') +
          '</form>'
        : '') +
      (admin() && health.openviking && c.state === '已完成'
        ? btn('archive', '归档脱敏时间线', id)
        : '') +
      '<h3 class="spaced">服务时间线</h3>' +
      events
        .map(
          (e) =>
            '<div class="entry"><b>' +
            esc(e.action) +
            '</b> · ' +
            esc(e.actor) +
            '　<small>' +
            time(e.happened) +
            '</small><p>' +
            esc(e.note) +
            '</p></div>'
        )
        .join('')
  )
  const op = modal.querySelector('#act [name=action]')
  if (op)
    op.addEventListener('change', () => {
      $('opFields').innerHTML = operationFields(op.value, c, evidence)
    })
}
function fresh() {
  session = uid()
  activeDevice = ''
  answer = null
}
let ontology, editingRule
const canEditOntology = () => ['staff', 'admin'].includes(user.role)
const actionNames = { CANCEL: '撤回', AMEND: '变更', REMIND: '催办', ESCALATE: '升级', SUPPLEMENT: '补充材料', REOPEN: '重新打开' }
const actionLabels = (rule) => ['查询', ...rule.actions.map((a) => actionNames[a])].join('、')
const conceptName = (key) => ontology.concepts[key]?.label || key
function ruleText(rule) {
  if (!rule) return '新增条目'
  if (rule.retired) return '停用 ' + rule.label
  if (rule.category === 'STATE') return rule.label + '（状态值 ' + rule.key + '） · ' + actionLabels(rule)
  return [conceptName(rule.from),rule.label,conceptName(rule.to)].join(' → ') +
    (rule.joins.length ? ' · ' + rule.joins.join('，') : ' · 仅描述业务关系')
}
function showChanges() {
  const names = { DRAFT:'草稿', PENDING:'待审核', REJECTED:'已驳回', PUBLISHED:'已发布' }
  const rows = ontology.changes.map((c) => {
    const own = c.author === user.name && canEditOntology()
    let buttons = ''
    if (own && c.status === 'DRAFT')
      buttons = btn('editOntologyDraft','编辑草稿',c.id) + btn('submitOntology','提交审核',c.id,'primary')
    if (user.role === 'technical' && c.author !== user.name && c.status === 'PENDING')
      buttons = btn('reviewOntology','审核变更',c.id,'primary')
    if (own && c.status === 'REJECTED') buttons = btn('retryOntology','重新起草',c.id)
    if (canEditOntology() && c.status === 'PUBLISHED' && c.before && !c.proposed.retired)
      buttons = btn('restoreOntology','按修改前的内容起草',c.id)
    return '<section class="ontology-change"><div class="row">' +
      tag(names[c.status] + (c.publishedRevision ? ' · 版本 ' + c.publishedRevision : '')) +
      '<small>' + esc(c.author) + ' · 草稿第 ' + c.draftRevision + ' 版 · ' + time(c.created) + '</small></div>' +
      changeDetails(c) +
      (c.opinion ? note(reviewText(c)) : '') + '<div class="row">' + buttons + '</div></section>'
  })
  open('本体变更', '<div class="ontology row">' + btn('ontology','返回本体') +
    '<span>当前发布版本 ' + ontology.revision + '</span></div>' + (rows.join('') || note('暂无变更')))
}
function reviewText(c) {
  return c.reviewer + ' · ' + time(c.decided) + ' · ' + c.opinion
}
function changeDetails(c) {
  return table(['核对项','内容'], [
    ['修改前',esc(ruleText(c.before))], ['修改后',esc(ruleText(c.proposed))], ['原因',esc(c.reason)]
  ])
}
function editRule(category, rule, draft) {
  const isState = category === 'STATE'
  const key = rule?.key
  const allowRetire = isState ? (Object.hasOwn(ontology.stateRules,key) && !Object.hasOwn(ontology.actionLimits,key)) :
    (Object.hasOwn(ontology.relations,key) && !ontology.baselineRelations.includes(key))
  const id = draft?.id || uid()
  editingRule = {id, category, key, baseRevision:draft?.baseRevision ?? ontology.revision,
    draftRevision:draft?.draftRevision || 0}
  const concepts = Object.entries(ontology.concepts).map(([k,v]) => [k,v.label])
  const choices = [['','请选择业务对象'],...concepts]
  const actions = Object.hasOwn(ontology.actionLimits,key) ? ontology.actionLimits[key] : ontology.availableActions
  const fields = isState ?
    note('查询始终可用。勾选助手可以建议的操作。实际办理仍按业务流程校验权限和状态。') +
    '<div class="row">' + actions.map((a) => '<label><input type="checkbox" name="actions" value="' +
      esc(a) + '" ' + (rule?.actions.includes(a) ? 'checked' : '') + '>' + esc(actionNames[a]) + '</label>').join('') + '</div>' :
    '<label>起点<select required name="from">' + options(choices,rule?.from) + '</select></label>' +
    '<label>终点<select required name="to">' + options(choices,rule?.to) + '</select></label>' +
    '<div class="row"><label>起点字段<select name="fromColumn"></select></label>' +
    '<label>终点字段<select name="toColumn"></select></label>' +
    btn('addJoin','添加条件') + '</div>' +
    '<label>关联条件（可选，每行一条）<textarea name="joins" maxlength="2000">' + esc(rule?.joins.join('\n')) + '</textarea></label>' +
    '<div id="joinHelp"></div>'
  open(isState ? '维护业务状态' : '维护业务关系',
    '<form id="ontologyDraft" class="ontology">' +
    note('审批后对全平台生效。请勿填写客户信息。' + (isState ? (key ? '状态值固定为“'+key+'”。' : '新增名称将作为状态值，需业务系统支持该状态。') : '关系用于描述对象关联，不会执行查询。')) +
    input('label', isState ? '状态显示名称' : '关系名称','text','maxlength="60" value="'+esc(rule?.label)+'"') +
    fields + (allowRetire ? '<label><input type="checkbox" name="retired" '+ (rule?.retired?'checked':'') +
      '>申请停用此条目（保留历史，不能同时修改内容）</label>' : '') + area('reason','变更原因',500) + send('保存草稿') + btn('ontology','返回本体') + '</form>')
  const f = $('ontologyDraft')
  f.elements.reason.value = draft?.reason || ''
  if (!isState) {
    const help = () => {
      const columns = (name) => ontology.concepts[f.elements[name].value]?.columns || []
      for (const side of ['from','to']) {
        const fields = columns(side)
        f.elements[side+'Column'].innerHTML = options(fields.length ? fields.map(x=>[x,x]) : [['','无可选字段']])
      }
      $('joinHelp').innerHTML = note('选择两端字段后点击“添加条件”。留空仅描述业务关系。更换对象后请核对原有关联条件。')
    }
    f.elements.from.addEventListener('change',help)
    f.elements.to.addEventListener('change',help)
    help()
  }
}
async function saveOntologyDraft(body,form) {
  const {id,key,category,baseRevision,draftRevision} = editingRule
  const label = body.label.trim()
  const rule = {category, key:key || (category === 'STATE' ? label : 'rel-' + id), label,
    from:body.from || '',to:body.to || '',joins:(body.joins || '').split('\n').map(x=>x.trim()).filter(Boolean),
    actions:form.getAll('actions'),retired:form.has('retired')}
  await api('agents/ontology/'+id+'/draft',{baseRevision,draftRevision,rule,reason:body.reason})
  await click('ontologyChanges')
}
async function click(action, id) {
  const host =
    '<label>供应商<select name="host">' +
    options(settings.hosts.map((x) => [x, x])) +
    '</select></label>'
  switch (action) {
    case 'page':
      page = id
      filter = ''
      break
    case 'close':
      modal.close()
      modal.replaceChildren()
      ontology = editingRule = null
      return
    case 'logout':
      await api('logout', {})
      return login()
    case 'create':
      return create(id)
    case 'quick':
      return create('', [id])
    case 'complain':
    case 'refund': {
      let c = claims.find((x) => x.id === id)
      return create(
        c.device || '',
        [action === 'complain' ? '投诉' : '退款'],
        '',
        id
      )
    }
    case 'addJoin': {
      const {fromColumn,toColumn,joins} = $('ontologyDraft').elements
      if (!fromColumn.value || !toColumn.value) throw Error('请先选择两端的业务对象和字段')
      const conditions = new Set(joins.value.split('\n').map(x=>x.trim()).filter(Boolean))
      conditions.add(fromColumn.value+'='+toColumn.value)
      joins.value = [...conditions].join('\n')
      return
    }
    case 'ontologyChanges':
      ontology = await api('agents/ontology')
      return showChanges()
    case 'editState':
      return editRule('STATE',ontology.stateRules[id])
    case 'editRelation':
      return editRule('RELATION',ontology.relations[id])
    case 'editOntologyDraft':
    case 'retryOntology':
    case 'restoreOntology':
    case 'submitOntology':
    case 'reviewOntology': {
      const c = ontology.changes.find(item=>item.id === id)
      if (action === 'submitOntology') {
        await api('agents/ontology/'+id+'/submit',{draftRevision:c.draftRevision})
        return click('ontologyChanges')
      }
      if (action === 'reviewOntology')
        return open('技术审核', '<form class="ontology" id="ontologyReview" data-id="'+esc(id)+'">' +
          note('提交人 ' + c.author + ' · 草稿第 ' + c.draftRevision + ' 版。通过后立即对全平台生效。') +
          changeDetails(c) + '<label>审核决定<select required name="approved"><option value="">请选择</option>' +
          '<option value="false">驳回</option><option value="true">通过并发布</option></select></label>' +
          area('opinion','审核意见',500) + send('确认审核') + btn('ontologyChanges','返回列表') + '</form>')
      const rule = action === 'restoreOntology' ? c.before : c.proposed
      return editRule(rule.category, action === 'retryOntology' && !c.before ? {...rule,key:null} : rule,
        action === 'editOntologyDraft' ? c : null)
    }
    case 'ontology': {
      const graph = await api('agents/ontology')
      ontology = graph
      const editor = canEditOntology()
      const concept = (id) => graph.concepts[id]?.label || id
      const group = (name, body) =>
        '<details><summary>' + esc(name) + '</summary>' + body + '</details>'
      return open(
        '业务本体',
        '<div class="ontology row">' + tag('发布版本 ' + graph.revision) +
        (editor ? btn('editRelation','新增关系') + btn('editState','新增状态') : '') +
        (graph.changes ? '<a href="/api/agents/ontology/'+graph.revision+'/business.ttl" download>导出已发布 TTL</a>' +
          btn('ontologyChanges','变更与审核','','primary') : '') + '</div>' +
        note('以下是业务规则和数据来源。查询具体记录、提交申请时仍需核对权限。') +
          group(
            '业务对象与字段',
            table(
              ['领域', '对象', '数据字段', '区分条件'],
              Object.entries(graph.domains).flatMap(([domain, ids]) =>
                ids.map((id) => {
                  const item = graph.concepts[id]
                  return [
                    esc(domain),
                    esc(item.label),
                    esc(item.columns.join(' · ') || '应用内定义'),
                    esc(item.matches.join(' · ') || '—'),
                  ]
                })
              )
            )
          ) +
          group(
            '业务关系与关联条件',
            table(
              ['从', '关系', '到', '关联条件', ...(editor ? ['操作'] : [])],
              Object.values(graph.relations).map((link) => [
                esc(concept(link.from)),
                esc(link.label),
                esc(concept(link.to)),
                esc(link.joins.join(' · ') || '—'),
                ...(editor ? [btn('editRelation','编辑',link.key)] : []),
              ])
            )
          ) +
          group('业务状态与建议动作',
            table(['状态值','显示名称','可建议操作',...(editor ? ['操作'] : [])],
              Object.values(graph.stateRules).map(rule => [
                esc(rule.key),esc(rule.label),esc(actionLabels(rule)),
                ...(editor ? [btn('editState','编辑',rule.key)] : [])
              ]))
          ) +
          group(
            '核查资料的来源',
            table(
              ['需核实的资料', '关联对象'],
              Object.values(graph.facts).map((fact) => [
                esc(fact.label),
                esc(fact.sources.map(concept).join(' · ')),
              ])
            )
          ) +
          table(
            ['诉求', '业务对象', '需核实的资料', '处理流程'],
            Object.entries(graph.routes).map(([k, v]) => [
              esc(k),
              esc(concept(v.object)),
              esc(v.facts.map((id) => graph.facts[id].label).join(' · ')),
              esc(v.workflow),
            ])
          )
      )
    }
    case 'generateReport':
      await api('reports', {})
      break
    case 'detail':
      return detail(id)
    case 'archive':
      await api('context/' + encodeURIComponent(id) + '/archive', {})
      modal.close()
      toast('归档已受理')
      break
    case 'task': {
      const [run, idx] = id.split('|'),
        row = runs.find((r) => r.id === run)
      const plan = JSON.parse(row.plan_json),
        task = plan.tasks[+idx]
      const original = plan.tasks.find(
        (x) => x.action === 'REMIND' && x.claimId
      )
      return create(
        task.device || original?.device || '',
        [task.kind],
        row.question,
        task.kind === '投诉' && original?.claimId ? original.claimId : ''
      )
    }
    case 'draft':
      return create(
        answer.device ||
          answer.plan.tasks?.find(
            (t) => t.action === 'CREATE' && t.status === '待确认'
          )?.device ||
          '',
        answer.plan.drafts,
        answer.content
      )
    case 'new':
      fresh()
      break
    case 'history': {
      let r = runs.find((t) => t.id === id)
      fresh()
      session = r.session_id
      current = r.release_id
      activeDevice = r.device
      break
    }
    case 'trace': {
      let steps = await api('runs/' + id),
        r = runs.find((x) => x.id === id)
      return open(
        '执行详情',
        note(
          'Run ' +
            id +
            '\nTrace ' +
            (r?.trace || '—') +
            '\n版本 ' +
            (r?.release_id || '—')
        ) +
          table(
            ['节点', '结果', '耗时'],
            steps.map((s) => [
              esc(s.stage),
              esc(s.outcome),
              s.elapsed_ms + ' ms',
            ])
          )
      )
    }
    case 'model':
      return open(
        '模型配置',
        '<form id="addModel">' +
          host +
          input('model', '模型标识') +
          input(
            'priceIn',
            '输入单价（元 / 百万 Token）',
            'number',
            'min="0" step="0.000001"'
          ) +
          input(
            'priceOut',
            '输出单价（元 / 百万 Token）',
            'number',
            'min="0" step="0.000001"'
          ) +
          input(
            'quota',
            '累计 Token 软额度',
            'number',
            'min="1" value="100000"'
          ) +
          send('保存模型') +
          '</form>'
      )
    case 'key':
      return open(
        '添加认证密钥',
        '<form id="addKey">' +
          host +
          input('label', '凭据名称') +
          input('key', 'API Key', 'password', 'autocomplete="new-password"') +
          '<label>授权范围<select name="modelRef">' +
          options([
            ['', '当前供应商全部模型'],
            ...settings.models.map((m) => [m.id, m.model + ' · ' + m.host]),
          ]) +
          '</select></label><label>有效期（留空长期）<input name="expiresAt" type="datetime-local"></label>' +
          send('加密保存') +
          '</form>'
      )
    case 'disable':
      if (!confirm('确认停用该密钥？')) return
      await api('keys/' + id + '/disable', {})
      break
    case 'version': {
      let r = await api('agents/' + id)
      return open(
        r.title + ' v' + r.revision,
        note(
          '知识范围 ' +
            r.knowledge +
            ' · 模型 ' +
            r.modelPolicy +
            ' · 历史 ' +
            (r.retainContext ? '保留' : '单轮') +
            ' · 压缩 ' +
            (r.compact ? '开启' : '关闭')
        ) +
          '<h3>Prompt</h3>' +
          note(r.prompt) +
          '<h3>Skill</h3>' +
          note(r.skill) +
          '<h3>本地工具</h3>' +
          note(
            r.code === 'care'
              ? 'service_snapshot · reviewer 复核'
              : r.code === 'insights'
              ? 'portfolio_counts'
              : r.knowledgeTool
              ? 'knowledge_lookup'
              : '无业务工具'
          )
      )
    }
    case 'documents': {
      const rows = await api('knowledge')
      return open(
        '内部知识',
        table(
          ['编号', '标题', ''],
          rows.map((r) => [
            esc(r.id),
            esc(r.title),
            btn('retire', '撤回', r.id, 'link'),
          ])
        ) +
          '<form id="knowledge">' +
          input('title', '资料名称') +
          area('body', '可供内部引用的脱敏正文', 3000) +
          send('添加条目') +
          '</form>'
      )
    }
    case 'policy': {
      const r = await api('jobs/policy')
      return open(
        '响应时限与日历',
        note(
          '优先使用合同期限。规则对新排期生效，既有截止时间不变。回访按自然小时计算。'
        ) +
          '<form id="responsePolicy"><input type="hidden" name="revision" value="' +
          r.revision +
          '">' +
          [
            ['acceptHours', '未接单提醒'],
            ['contactHours', '未联系提醒'],
            ['defaultHours', '无合同默认时限'],
            ['visitHours', '确认后回访'],
          ]
            .map(([k, v]) =>
              input(
                k,
                v + '（小时）',
                'number',
                'min="1" max="8760" value="' + r[k] + '"'
              )
            )
            .join('') +
          '<label><input type="checkbox" name="workingDays" ' +
          (r.workingDays ? 'checked' : '') +
          '>只计算周一至周五，跳过假期</label><label>排除日期（逗号分隔）<input name="holidays" placeholder="2027-01-01" value="' +
          esc(r.holidays) +
          '"></label>' +
          send('保存规则') +
          '</form>'
      )
    }
    case 'retire':
      if (confirm('撤回后新检索将不再引用此条目，历史答复仍保留。确认撤回？')) {
        await api('knowledge/' + encodeURIComponent(id) + '/retire', {})
        modal.close()
        return click('documents')
      }
      return
    case 'settle':
      return open(
        '核对平台账单',
        note('请求 ' + id + ' · 确认后不可覆盖，不触发扣款。') +
          '<form id="bill" data-id="' +
          esc(id) +
          '">' +
          input('reference', '供应商账单行号') +
          input(
            'amount',
            '结算金额（元）',
            'number',
            'min="0" step="0.000000001"'
          ) +
          send('确认对账') +
          '</form>'
      )
    case 'reviewQueue': {
      const reviews = await api('releases')
      return open(
        '版本审核',
        reviews.length
          ? reviews
              .map(
                (r) =>
                  '<details><summary>' +
                  esc(r.title) +
                  ' · ' +
                  esc(r.code) +
                  ' v' +
                  r.revision +
                  '</summary>' +
                  note(
                    '申请人 ' +
                      r.applicant +
                      ' · 评测 ' +
                      r.test_run +
                      ' · ' +
                      r.elapsed_ms +
                      ' ms · 工具调用 ' +
                      r.calls +
                      ' 次 · 要求工具 ' +
                      (r.required_tool || '无')
                  ) +
                  note(
                    '知识 ' +
                      r.knowledge +
                      ' · 模型 ' +
                      r.model_policy +
                      ' · 历史 ' +
                      r.retain_context +
                      ' · 压缩 ' +
                      r.compact
                  ) +
                  note(r.prompt) +
                  note(r.skill) +
                  '<form id="releaseReview-' +
                  esc(r.id) +
                  '" data-id="' +
                  esc(r.id) +
                  '"><label>结论<select required name="approved"><option value="">请选择</option><option value="true">批准发布</option><option value="false">驳回</option></select></label>' +
                  area('opinion', '审核意见', 600) +
                  send('提交结论') +
                  '</form></details>'
              )
              .join('')
          : note('暂无待审版本')
      )
    }
    case 'activate':
      if (!confirm('已独立调试并通过本版本模型评测，提交技术岗审核？')) return
      await api('releases/' + id + '/submit', {})
      break
    case 'use':
      current = id
      if (agents.find((a) => a.id === id)?.model_policy === 'SYSTEM') {
        model = 'system'
        credential = ''
      }
      page = 'chat'
      fresh()
      break
    case 'publish':
      return open(
        '新建助手草稿',
        '<form id="publish">' +
          input(
            'code',
            '标识（相同标识新增版本）',
            'text',
            'pattern="[a-z][a-z0-9\\-]{1,35}"'
          ) +
          input('title', '名称') +
          area('prompt', '系统 Prompt', 3000) +
          area('skill', '专属 Skill 步骤', 2600) +
          '<label>绑定知识库<select name="knowledge"><option value="NONE">不使用知识库</option><option value="INTERNAL">内部知识 · 本地检索</option><option value="WEKNORA">WeKnora · 部署指定库</option></select></label>' +
          '<label>模型策略<select name="modelPolicy"><option value="SELECT">运行时选择</option><option value="SYSTEM">固定系统模型</option></select></label>' +
          [
            ['knowledgeTool', '允许 knowledge_lookup 只读工具'],
            ['retainContext', '保留跨轮上下文'],
            ['compact', '允许本轮压缩'],
          ]
            .map(
              ([k, v]) =>
                '<label><input type="checkbox" name="' +
                k +
                '" ' +
                (['retainContext', 'compact'].includes(k) ? 'checked' : '') +
                '>' +
                v +
                '</label>'
            )
            .join('') +
          note(
            '绑定知识的版本仅内部人员可用。开启工具后由模型取证，否则直接拼接检索结果。请勿录入密钥。'
          ) +
          note(
            '草稿独立调试后，进入评测中心执行同版本模型评测，合格后提交技术岗审核。被驳回时用原标识新建修订版本。'
          ) +
          send('保存草稿') +
          '</form>'
      )
    case 'scenario': {
      let test = id
        ? (await api('evaluations/model')).find((t) => t.run_id === id)
        : null
      let pairs = settings.models.flatMap((m) =>
        settings.keys
          .filter(
            (k) =>
              k.active &&
              k.host === m.host &&
              (!k.model_ref || k.model_ref === m.id)
          )
          .map((k) => [m.id + '|' + k.id, m.model + ' · ' + k.label])
      )
      if (settings.defaultModel)
        pairs.unshift(['system|', settings.defaultModel + ' · 系统'])
      if (!pairs.length) throw Error('请先配置可用的模型和凭据')
      open(
        '模型评测',
        '<form id="scenario"><label>助手版本<select name="release">' +
          options(
            agents.map((a) => [a.id, a.title + ' v' + a.revision]),
            test?.release_id || current
          ) +
          '</select></label><label>模型与密钥<select name="pair">' +
          options(pairs) +
          '</select></label><label>参考订单<select name="device">' +
          deviceOptions(test?.device) +
          '</select></label>' +
          area('question', '测试问题') +
          input('required', '必含词（用顿号分隔）') +
          '<label>禁止词<input name="forbidden"></label><label>必经业务工具<select name="tool">' +
          options(
            [
              ['', '不限'],
              ['service_snapshot', 'service_snapshot'],
              ['portfolio_counts', 'portfolio_counts'],
              ['knowledge_lookup', 'knowledge_lookup'],
            ],
            test?.required_tool
          ) +
          '</select></label>' +
          input('maxCalls', '最多业务工具调用', 'number', 'min="0" value="2"') +
          input(
            'maxMillis',
            '最长耗时（毫秒）',
            'number',
            'min="1" value="15000"'
          ) +
          send('确认调用模型并计量') +
          '</form>'
      )
      if (test) {
        const f = $('scenario').elements
        f.question.value = test.question
        f.required.value = test.required_terms
        f.forbidden.value = test.forbidden_terms || ''
        f.maxCalls.value = test.max_calls
        f.maxMillis.value = test.max_millis
      }
      return
    }
    case 'evaluate':
      await api('evaluations', {})
      break
    case 'retry':
      await api('jobs/' + id + '/retry', {})
      break
  }
  await render()
}
document.addEventListener('click', async (e) => {
  const b = e.target.closest('button[data-action]')
  if (!b) return
  b.disabled = true
  try {
    await click(b.dataset.action, b.dataset.id)
  } catch (err) {
    fail(err)
  } finally {
    b.disabled = false
  }
})
function fail(err) {
  if (modal.open) modal.querySelector('.alert').textContent = err.message
  else if ($('login'))
    $('login').querySelector('.alert').textContent = err.message
  else toast(err.message)
}
document.addEventListener('input', (e) => {
  if (e.target.id === 'filter') {
    filter = e.target.value
    $('filtered').innerHTML = filtered()
  }
})
document.addEventListener('change', (e) => {
  switch (e.target.id) {
    case 'agent':
      current = e.target.value
      fresh()
      render().catch(fail)
      break
    case 'model':
      model = e.target.value
      credential = ''
      updateKeys()
      break
    case 'key':
      credential = e.target.value
      break
    case 'device':
      activeDevice = e.target.value
      answer = null
      document.querySelector('[data-action=draft]')?.remove()
      break
  }
})
document.addEventListener('submit', async (e) => {
  e.preventDefault()
  const f = e.target,
    form = new FormData(f),
    body = Object.fromEntries(form),
    button = e.submitter || f.querySelector('button'),
    text = button.textContent
  button.disabled = true
  button.textContent = '处理中…'
  try {
    if (f.id.startsWith('releaseReview-')) {
      await api('releases/' + encodeURIComponent(f.dataset.id) + '/review', {
        ...body,
        approved: body.approved === 'true',
      })
      modal.close()
      await render()
      return
    }
    switch (f.id) {
      case 'ontologyDraft':
        return await saveOntologyDraft(body,form)
      case 'ontologyReview': {
        const change = ontology.changes.find(item=>item.id===f.dataset.id)
        await api('agents/ontology/'+change.id+'/review',{draftRevision:change.draftRevision,
          approved:body.approved==='true',opinion:body.opinion})
        return await click('ontologyChanges')
      }
      case 'login':
        user = await api('login', body)
        page = 'home'
        filter = ''
        current = null
        model = 'rules'
        credential = ''
        fresh()
        break
      case 'scenario': {
        const [model, credential] = body.pair.split('|')
        delete body.pair
        await api('evaluations/model', {
          ...body,
          model,
          credential,
          maxCalls: +body.maxCalls,
          maxMillis: +body.maxMillis,
        })
        break
      }
      case 'linkOrder':
        await api('claims/' + encodeURIComponent(f.dataset.id) + '/order', {
          ...body,
          revision: +body.revision,
        })
        toast('已关联')
        break
      case 'upload': {
        const res = await fetch(
          '/api/claims/' + encodeURIComponent(f.dataset.id) + '/evidence',
          { method: 'POST', headers: { 'X-Care': '1' }, body: form }
        )
        if (!res.ok)
          throw Error(
            (await res.json().catch(() => null))?.error ||
              '上传失败，请检查大小和权限'
          )
        toast('已保存材料')
        return detail(f.dataset.id)
      }
      case 'order':
        body.kinds = form.getAll('kinds')
        if (!body.kinds.length) throw Error('请至少选择一项')
        toast('已创建 ' + (await api('cases', body)).id)
        answer = null
        page = 'cases'
        filter = ''
        break
      case 'act':
        for (const k of ['revision', 'amount', 'hours', 'fee', 'rating'])
          if (k in body) body[k] = Number(body[k])
        if ('quoted' in body) body.quoted = body.quoted === 'true'
        await api('claims/' + encodeURIComponent(f.dataset.id), body)
        toast('已更新')
        break
      case 'ask': {
        if (!['rules', 'system'].includes(model) && !credential)
          throw Error('请选择匹配该模型供应商的个人密钥')
        const turn = session
        const result = await streamChat(
          {
            ...body,
            session,
            device: activeDevice,
            release: current,
            model,
            credential,
          },
          button
        )
        if (turn !== session || page !== 'chat') return
        answer = { ...result, content: body.content }
        activeDevice = answer.device
        break
      }
      case 'addModel':
        for (const k of ['quota', 'priceIn', 'priceOut'])
          body[k] = Number(body[k])
        await api('models', body)
        break
      case 'addKey':
        body.modelRef ||= null
        body.expiresAt = body.expiresAt
          ? new Date(body.expiresAt).getTime()
          : null
        await api('keys', body)
        f.reset()
        break
      case 'responsePolicy':
        body.workingDays = form.has('workingDays')
        await api('jobs/policy', body)
        break
      case 'bill':
        await api('billing/' + encodeURIComponent(f.dataset.id), body)
        break
      case 'knowledge':
        await api('knowledge', body)
        break
      case 'publish':
        for (const k of ['knowledgeTool', 'retainContext', 'compact'])
          body[k] = form.has(k)
        await api('agents', body)
        break
    }
    modal.close()
    await render()
  } catch (err) {
    fail(err)
  } finally {
    button.disabled = false
    button.textContent = text
  }
})
fresh()
api('me')
  .then((a) => {
    user = a
    return render()
  })
  .catch((err) => {
    if (!$('login')) fail(err)
  })

async function streamChat(body, button) {
  const messages = $('messages')
  const preview = document.createElement('div')
  preview.className = 'bubble'
  preview.setAttribute('aria-label', '生成中的回答')
  preview.style.whiteSpace = 'pre-wrap'
  const update = (event, text) => {
    if (body.session !== session || !messages?.isConnected || page !== 'chat') return
    if (event === 'reset') {
      preview.replaceChildren()
      preview.remove()
    } else if (text) {
      if (!preview.isConnected) messages.append(preview)
      preview.append(document.createTextNode(text))
      messages.scrollTop = messages.scrollHeight
    }
  }
  try {
    return await readChatEvents(body, button, update)
  } finally {
    preview.remove()
  }
}
async function readChatEvents(body, button, update) {
  const res = await fetch('/api/chat/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-Care': '1' },
    body: JSON.stringify(body),
  })
  if (res.status === 401) {
    login()
    throw Error('请重新登录')
  }
  if (!res.ok) throw Error('无法开始对话，请检查输入')
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
  let buffer = ''
  while (true) {
    const { value, done } = await reader.read()
    if (done) break
    buffer += value
    const chunks = buffer.replaceAll('\r\n', '\n').split('\n\n')
    buffer = chunks.pop()
    for (const block of chunks) {
      const event = block
        .split('\n')
        .find((x) => x.startsWith('event:'))
        ?.slice(6)
        .trim()
      const content = block
        .split('\n')
        .filter((x) => x.startsWith('data:'))
        .map((x) => x.slice(5))
        .join('\n')
      if (!content) continue
      const payload = JSON.parse(content)
      if (event === 'reset' || event === 'delta') update(event, payload.text)
      if (event === 'result') return payload
      if (event === 'failure')
        throw Error(payload.message + ' · ' + payload.trace.slice(0, 8))
      if (event === 'progress') button.textContent = payload.message
    }
  }
  throw Error('连接中断，请刷新历史会话核对结果，避免重复计费。')
}
