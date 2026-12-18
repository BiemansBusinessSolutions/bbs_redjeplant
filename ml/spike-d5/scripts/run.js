const { chromium } = require('playwright');
(async () => {
  const b = await chromium.launch();
  for (const f of process.argv[2].split(','))
    for (const t of [1, 4]) {
      const pg = await b.newPage();
      await pg.goto('http://localhost:8765/bench.html'); await pg.waitForFunction('window.ready');
      console.log(JSON.stringify(await pg.evaluate(([f, t]) => window.bench(f, t, 10), [f, t])));
      await pg.close();
    }
  await b.close();
})();
