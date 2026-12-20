const { chromium } = require('playwright')
const assert = require('node:assert/strict')
;(async () => {
  const browser = await chromium.launch({
    executablePath: process.env.CARE_CHROME,
    headless: true,
  })
  // 仅在隔离脚本内使用本机替身。第二段必须等页面显示第一段之后才能发送。
  let finishAnswer
  let calls = 0
  const modelServer = require('node:http').createServer(async (req, res) => {
    let raw = ''
    for await (const part of req) raw += part
    const request = JSON.parse(raw)
    if (req.headers.authorization !== 'Bearer local-browser-fixture' || request.max_tokens !== 4096) {
      res.writeHead(401).end()
      return
    }
    if (req.url !== '/v1/chat/completions' || request.model !== 'browser-contract') {
      res.writeHead(400).end()
      return
    }
    calls++
    if (!request.stream) {
      res.writeHead(200, {'Content-Type':'application/json'})
      res.end(JSON.stringify({id:'call-test',object:'chat.completion',created:1777000000,model:request.model,
        choices:[{index:0,message:{role:'assistant',content:'完整返回'},finish_reason:'stop'}],
        usage:{prompt_tokens:12,completion_tokens:2,total_tokens:14}}))
      return
    }
    res.writeHead(200, {'Content-Type':'text/event-stream','Cache-Control':'no-cache'})
    const chunk = (delta, reason=null) => res.write('data: '+JSON.stringify({
      id:'stream-test',object:'chat.completion.chunk',created:1777000000,model:request.model,
      choices:[{index:0,delta,finish_reason:reason}],
      ...(reason ? {usage:{prompt_tokens:12,completion_tokens:3,total_tokens:15}} : {})
    })+'\n\n')
    chunk({role:'assistant',reasoning_content:'内部思考不可见'})
    chunk({content:'第一段<测试>'})
    finishAnswer = () => {
      chunk({content:'，第二段'})
      chunk({},'stop')
      res.end('data: [DONE]\n\n')
    }
  })
  if (process.env.CARE_TEST_MODEL_PORT) await new Promise((resolve,reject) =>
    modelServer.once('error',reject).listen(Number(process.env.CARE_TEST_MODEL_PORT),'127.0.0.1',resolve))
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
    await click('page','reports')
    await p.locator('[data-action=ontology]:visible').click()
    await click('editRelation')
    await p.fill('#ontologyDraft [name=label]', '售后联络人')
    await p.selectOption('#ontologyDraft [name=from]', 'Enterprise')
    await p.selectOption('#ontologyDraft [name=to]', 'Contact')
    await p.selectOption('#ontologyDraft [name=fromColumn]','customer_account.id')
    await p.selectOption('#ontologyDraft [name=toColumn]','customer_contact.account_id')
    await click('addJoin')
    assert.equal(await p.inputValue('#ontologyDraft [name=joins]'),'customer_account.id=customer_contact.account_id')
    await p.fill('#ontologyDraft [name=reason]', '核对企业联系人')
    await p.click('#ontologyDraft button.primary')
    await click('editOntologyDraft')
    await p.fill('#ontologyDraft [name=label]', '售后联系窗口')
    await p.click('#ontologyDraft button.primary')
    await click('submitOntology')
    await wait('待审核')
    await click('close')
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
    await click('page','reports')
    await p.locator('[data-action=ontology]:visible').click()
    assert.equal(await p.locator('[data-action=editRelation]').count(),0)
    await click('ontologyChanges')
    await click('reviewOntology')
    await p.selectOption('#ontologyReview [name=approved]','true')
    await p.fill('#ontologyReview [name=opinion]','关系及字段已核对')
    await p.click('#ontologyReview button.primary')
    await wait('已发布 · 版本 1')
    await click('close')
    await click('logout')
    await login('admin')
    await click('page', 'reports')
    await p.locator('[data-action=ontology]:visible').click()
    await p.locator('dialog td:visible').filter({ hasText: /^费用复核申请$/ }).first().waitFor()
    await p.getByText('业务对象与字段', { exact: true }).click()
    await wait('claim.kind=费用复核')
    await p.getByText('业务关系与关联条件', { exact: true }).click()
    await wait('本单联系人')
    await wait('售后联系窗口')
    const downloading = p.waitForEvent('download')
    await p.getByText('导出已发布 TTL').click()
    const download = await downloading
    assert.equal(download.suggestedFilename(),'business-v1.ttl')
    assert.ok(require('node:fs').readFileSync(await download.path(),'utf8').includes('售后联系窗口'))
    await p.getByText('核查资料的来源', { exact: true }).click()
    await wait('退款申请 · 退款审批 · 退款执行记录')
    await p.getByText('业务状态与建议动作',{exact:true}).click()
    await click('editState','待受理')
    await p.uncheck('#ontologyDraft [value=CANCEL]')
    await p.fill('#ontologyDraft [name=reason]','测试状态维护')
    await p.click('#ontologyDraft button.primary')
    await wait('测试状态维护')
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
    if (process.env.CARE_TEST_MODEL_PORT) {
      await click('page','chat')
      const previousForm = await p.waitForSelector('#ask')
      await click('new')
      await p.waitForFunction(form => !form.isConnected, previousForm)
      await p.selectOption('#model','system')
      await p.fill('#ask textarea','查询设备服务进度')
      const outgoing = p.waitForRequest(r=>r.url().endsWith('/api/chat/stream'))
      await p.click('#ask button')
      const posted = (await outgoing).postDataJSON()
      if (process.env.APP_AGENT_RESPONSE_MODE === 'call') {
        await wait('完整返回')
        const transcript = await p.evaluate(() => window.careEventLog)
        assert.match(transcript, /event:progress[\s\S]*event:result[\s\S]*完整返回/)
        assert.doesNotMatch(transcript, /event:(reset|delta|failure)/)
      } else {
        await p.getByText('第一段<测试>',{exact:true}).waitFor({timeout:12000})
        assert.equal(await p.getByText('内部思考不可见').count(),0)
        finishAnswer()
        await wait('第一段<测试>，第二段')
        const transcript = await p.evaluate(()=>window.careEventLog)
        assert.match(transcript,/event:delta[\s\S]*第一段[\s\S]*event:delta[\s\S]*第二段[\s\S]*event:result/)
        assert.doesNotMatch(transcript,/内部思考不可见|event:failure/)
      }
      const complete = await p.request.post(process.env.CARE_URL+'/api/chat',{
        headers:{'X-Care':'1'},data:{...posted,session:'call-browser-test'}})
      assert.equal((await complete.json()).answer,'完整返回')
      assert.equal(calls,2)
      console.log(process.env.APP_AGENT_RESPONSE_MODE === 'call'
        ? 'PASS call mode via SSE without deltas, JSON and one request per turn'
        : 'PASS Flux first delta before completion, hidden reasoning, call and one request per turn')
    }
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
    modelServer.closeAllConnections()
    modelServer.close()
    await browser.close()
  }
})()
