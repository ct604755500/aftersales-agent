const { chromium } = require('playwright')
const assert = require('node:assert/strict')
;(async () => {
  const browser = await chromium.launch({
    executablePath: process.env.CARE_CHROME,
    headless: true,
  })
  const p = await browser.newPage({ viewport: { width: 1360, height: 900 } })
  p.setDefaultTimeout(4500)
  const errors = []
  p.on('pageerror', (err) => errors.push(err.message))
  p.on('response', (r) => {
    if (r.status() >= 400 && r.status() !== 401)
      console.log('error', r.status(), r.url())
  })
  const click = (a, id) =>
    p
      .locator(
        '[data-action="' + a + '"]' + (id ? '[data-id="' + id + '"]' : '')
      )
      .first()
      .click()
  const wait = (txt) => p.getByText(txt, { exact: true }).first().waitFor()
  const login = async (n) => {
    await p.fill('[name=username]', n)
    await p.fill('[name=password]', 'local-' + n)
    await p.click('#login button')
    await p.waitForSelector('.metric')
  }
  const action = async (kind, op, device = 'LH-003') => {
    const row = p
      .locator('tbody tr')
      .filter({ hasText: device })
      .filter({ hasText: kind })
      .first()
    await row.locator('button').click()
    await p.selectOption('#act select', { label: op })
    if (kind === '退款' && ['送审', '登记到账'].includes(op))
      await p.fill('#act [name=amount]', '3100.50')
    if (op === '登记到账') await p.fill('#act [name=reference]', 'TEST-REF-01')
    await p.fill('#act textarea', '业务验收记录')
    await p.click('#act button')
    await p.waitForSelector('dialog', { state: 'hidden' })
    await p.waitForLoadState('networkidle')
  }
  try {
    await p.goto(process.env.CARE_URL || 'http://127.0.0.1:18196')
    await login('client')
    assert.equal(await p.locator('[data-action=register]').count(), 0)
    await click('create')
    await p.check('[value="换货"]')
    await p.fill('#order textarea', '售后验收，暂未核对订单')
    await p.click('#order button')
    await p.waitForSelector('#filter')
    let row = p.locator('tr').filter({ hasText: '待核对订单' }).first()
    await row.locator('button').click()
    await p.selectOption('#linkOrder select', 'LH-003')
    await p.click('#linkOrder button')
    await p.waitForLoadState('networkidle')
    await p
      .locator('tr')
      .filter({ hasText: '换货' })
      .first()
      .locator('button')
      .click()
    await p.locator('dialog summary').filter({ hasText: '凭证与材料' }).click()
    await p.setInputFiles('input[type=file]', {
      name: 'a.pdf',
      mimeType: 'application/pdf',
      buffer: Buffer.from('%PDF-1.7\\n%%EOF'),
    })
    await p.click('#upload button')
    await p.waitForSelector('dialog a[href^="/api/evidence/"]', {
      state: 'attached',
    })
    await click('close')
    await action('换货', '撤回')
    await click('page', 'home')
    await p.waitForSelector('.metric')
    await p.screenshot({ path: 'target/home.png' })
    await click('page', 'chat')
    await p.fill(
      '#ask textarea',
      '一号车间的设备帮我申请维修，二号车间那台上次的维修费用我不同意。另外，帮我查一下之前申请的退款什么时候到账。'
    )
    await p.click('#ask button')
    await wait('LH-001 · 申请 · 维修')
    await wait('LH-002 · 申请 · 费用复核')
    await wait('LH-005 · 查询 · 退款')
    await p.selectOption('#device', 'LH-003')
    await p.fill('#ask textarea', '请帮我申请维修和退款')
    // 浏览器可能在页面读完后丢弃消息流。测试先复制一份用于检查，页面继续读取原始消息。
    await p.evaluate(() => {
      const fetch = window.fetch.bind(window)
      window.fetch = async (...args) => {
        const response = await fetch(...args)
        if (response.url.endsWith('/api/chat/stream')) {
          window.careEventLog = response.clone().text()
        }
        return response
      }
    })
    const stream = p.waitForResponse((r) =>
      r.url().endsWith('/api/chat/stream')
    )
    await p.click('#ask button')
    const response = await stream
    assert.match(response.headers()['content-type'], /text\/event-stream/)
    await p.waitForFunction(() => Boolean(window.careEventLog))
    const events = await p.evaluate(() => window.careEventLog)
    assert.match(
      events,
      /event:progress[\s\S]+已完成业务快照[\s\S]+event:result/
    )
    assert.doesNotMatch(events, /event:failure/)
    await click('draft')
    await p.click('#order button')
    await p.waitForSelector('#filter')
    await action('退款', '撤回')
    await click('page', 'runs')
    await click('trace')
    await wait('本地规则')
    await click('close')
    await click('logout')
    await login('service')
    await click('page', 'cases')
    await action('维修', '受理')
    await action('维修', '派工')
    await click('create')
    await p.selectOption('#order select', 'LH-003')
    await p.check('[value="费用复核"]')
    await p.fill('#order textarea', '核对费用')
    await p.click('#order button')
    await p.waitForLoadState('networkidle')
    await action('费用复核', '受理')
    await action('费用复核', '送审')
    await click('logout')
    await login('admin')
    await click('page', 'cases')
    await action('费用复核', '批准')
    await click('page', 'models')
    await click('key')
    await p.fill('#addKey [name=label]', '验收密钥')
    await p.fill('#addKey [name=key]', 'contract-test-only')
    await p.click('#addKey button')
    await wait('验收密钥')
    await click('page', 'agents')
    await click('documents')
    await p.fill('#knowledge [name=title]', '调试手册')
    await p.fill('#knowledge [name=body]', '使用只读资料')
    await p.click('#knowledge button')
    await p.waitForSelector('dialog', { state: 'hidden' })
    await click('documents')
    await wait('调试手册')
    p.once('dialog', (d) => d.accept())
    await click('retire')
    await p.getByText('调试手册').waitFor({ state: 'hidden' })
    await click('close')
    await click('publish')
    await p.fill('#publish [name=code]', 'new-assistant')
    await p.fill('#publish [name=title]', '新助手')
    await p.fill('#publish [name=prompt]', '演示')
    await p.fill('#publish [name=skill]', '测试')
    await p.click('#publish button')
    await wait('新助手')
    await wait('草稿')
    await click('logout')
    await login('technical')
    await click('page', 'agents')
    assert.equal(await p.getByText('新助手', { exact: true }).count(), 0)
    await click('reviewQueue')
    await wait('暂无待审版本')
    await click('close')
    await click('logout')
    await login('admin')
    await click('page', 'reports')
    await click('ontology')
    await p.locator('dialog td:visible').filter({ hasText: /^费用复核申请$/ }).first().waitFor()
    await p.getByText('业务对象与字段', { exact: true }).click()
    await wait('claim.kind=费用复核')
    await p.getByText('业务关系与关联条件', { exact: true }).click()
    await wait('本单联系人')
    await p.getByText('核查资料的来源', { exact: true }).click()
    await wait('退款申请 · 退款审批 · 退款执行记录')
    await click('close')
    await click('generateReport')
    await p.waitForSelector('details')
    await click('page', 'jobs')
    await click('policy')
    await p.fill('#responsePolicy [name=visitHours]', '36')
    await p.click('#responsePolicy button')
    await p.waitForSelector('dialog', { state: 'hidden' })
    await click('policy')
    assert.equal(await p.inputValue('#responsePolicy [name=visitHours]'), '36')
    await click('close')
    await click('page', 'eval')
    await click('evaluate')
    await wait('24 / 24')
    for (let k of [
      'jobs',
      'models',
      'usage',
      'agents',
      'progress',
      'reports',
    ]) {
      await click('page', k)
      await p.waitForLoadState('networkidle')
    }
    // 模拟客户多次维修后提交退款申请。依次切换岗位，核对同一笔申请的处理进度，测试期间不调用财务系统。
    const switchUser = async (n) => {
      await click('logout')
      await login(n)
      await click('page', 'cases')
      await p.waitForSelector('#filter')
    }
    await switchUser('client')
    await click('create')
    await p.selectOption('#order [name=device]', 'LH-001')
    await p.check('#order [value=退款]')
    await p.fill('#order textarea', '维修三次后仍复发，申请退款')
    await p.click('#order button')
    await p.waitForSelector('dialog', { state: 'hidden' })
    const refundRow = p
      .locator('tbody tr')
      .filter({ hasText: 'LH-001' })
      .filter({ hasText: '退款' })
      .first()
    await refundRow.locator('button').click()
    let count = 0
    for (const category of ['申请函', '验收记录', '异常证据']) {
      await p
        .locator('dialog summary')
        .filter({ hasText: '凭证与材料' })
        .click()
      await p.selectOption('#upload select', category)
      await p.setInputFiles('#upload input[type=file]', {
        name: 'evidence.pdf',
        mimeType: 'application/pdf',
        buffer: Buffer.from('%PDF-1.7\\n' + category + '\\n%%EOF'),
      })
      await p.click('#upload button')
      await p
        .locator('dialog a[href^="/api/evidence/"]')
        .nth(count++)
        .waitFor({ state: 'attached' })
    }
    await click('close')
    await switchUser('service')
    await action('退款', '受理', 'LH-001')
    await action('退款', '送审', 'LH-001')
    for (const role of ['admin', 'technical', 'commercial', 'finance']) {
      await switchUser(role)
      await action('退款', '批准', 'LH-001')
    }
    assert.match(await refundRow.innerText(), /待付款核对/)
    await action('退款', '登记到账', 'LH-001')
    await switchUser('client')
    await action('退款', '确认', 'LH-001')
    assert.match(await refundRow.innerText(), /已完成/)
    await p.setViewportSize({ width: 390, height: 844 })
    await click('page', 'home')
    await p.waitForSelector('.metric')
    assert(
      await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth)
    )
    assert.deepEqual(errors, [])
    console.log('PASS browser')
  } catch (e) {
    console.log(errors, (await p.locator('body').innerText()).slice(-500))
    throw e
  } finally {
    await browser.close()
  }
})()
