/**
 * 阶段 0 专项验证：localStorage 是否按「端口」分区。
 *
 * 背景：旧版用 web.loadUrl("http://127.0.0.1:" + port + "/index.html") 加载页面，
 * port 由 LocalServer 在 8791–8795 之间挑第一个空闲端口。浏览器按 origin
 * （scheme + host + port）隔离 localStorage，所以数据可能落在 8791..8795 任一个。
 *
 * 本脚本用同一套端口复现这份行为，结论写进 docs/localstorage-origin.md。
 *
 * 运行：node tools/baseline/origin-probe.js
 * 依赖：playwright（仅本机取证用，不进 App 依赖）
 */
const http = require('http');
const { chromium } = require('/opt/vm/preinstall/npm-global/lib/node_modules/playwright');

const PORTS = [8791, 8792, 8793, 8794, 8795];
const PROBE = '/probe.html';

const PAGE = `<!doctype html><meta charset="utf-8"><title>probe</title><body>probe</body>`;

function serve(port) {
  return new Promise((resolve, reject) => {
    const srv = http.createServer((req, res) => {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      res.end(PAGE);
    });
    srv.on('error', reject);
    srv.listen(port, '127.0.0.1', () => resolve(srv));
  });
}

(async () => {
  const servers = [];
  for (const p of PORTS) servers.push(await serve(p));
  const br = await chromium.launch({ executablePath: '/usr/local/bin/chromium', args: ['--no-sandbox'] });
  const ctx = await br.newContext();                    // 同一个 context：localStorage 共享同一批 origin
  const out = {};

  const writeAt = async (port, value) => {
    const pg = await ctx.newPage();
    await pg.goto(`http://127.0.0.1:${port}${PROBE}`);
    await pg.evaluate((v) => localStorage.setItem('neuq_app_v1', v), value);
    await pg.close();
  };
  const readAt = async (port, path = PROBE) => {
    const pg = await ctx.newPage();
    await pg.goto(`http://127.0.0.1:${port}${path}`);
    const v = await pg.evaluate(() => localStorage.getItem('neuq_app_v1'));
    const origin = await pg.evaluate(() => location.origin);
    await pg.close();
    return { v, origin };
  };

  // 1) 在 8791 写入，回到 8791 读（同 origin，应读到）
  await writeAt(8791, '{"owner":"8791"}');
  out.sameOriginRead = await readAt(8791);

  // 2) 换到 8792 读（不同 origin，应为 null）
  out.otherPortRead = await readAt(8792);

  // 3) 同 origin 不同路径（应共享）
  out.sameOriginOtherPath = await readAt(8791, '/other.html');

  // 4) 在 8792 写一份不同内容，两个 origin 各自独立
  await writeAt(8792, '{"owner":"8792"}');
  out.isolatedA = await readAt(8791);
  out.isolatedB = await readAt(8792);

  // 5) 8799：LocalServer 在所有候选端口都失败时的回落值，但那里并没有服务
  try {
    const pg = await ctx.newPage();
    await pg.goto('http://127.0.0.1:8799/probe.html', { timeout: 3000 });
    out.fallback8799 = 'unexpected-success';
    await pg.close();
  } catch (e) {
    out.fallback8799 = 'ERR_CONNECTION_REFUSED（加载失败，页面不会出现）';
  }

  console.log(JSON.stringify(out, null, 2));
  await br.close();
  for (const s of servers) s.close();
})().catch((e) => { console.error(e); process.exit(1); });
