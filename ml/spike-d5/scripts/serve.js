const http = require('http'), fs = require('fs'), path = require('path');
const types = { '.html': 'text/html', '.mjs': 'text/javascript', '.js': 'text/javascript', '.wasm': 'application/wasm', '.onnx': 'application/octet-stream' };
http.createServer((q, r) => {
  const p = path.join(__dirname, decodeURIComponent(q.url.split('?')[0]));
  fs.stat(p, (e, st) => {
    if (e || !st.isFile()) { r.writeHead(404); return r.end(); }
    r.writeHead(200, { 'Content-Type': types[path.extname(p)] || 'application/octet-stream', 'Cross-Origin-Opener-Policy': 'same-origin', 'Cross-Origin-Embedder-Policy': 'require-corp' });
    fs.createReadStream(p).pipe(r);
  });
}).listen(8765);
