// 开发服务器配置：本目录下的 *.js 会被原文拼接进 webpack.config.js。
// ⚠️ 必须以 `;` 开头且不写 IIFE：前一段没有分号，以 `(` / `[` 开头会被当成函数调用。
;
config.devServer = config.devServer || {};
config.devServer.host = '0.0.0.0';
config.devServer.port = 8097;
// 经 nginx / 隧道用 Host 头访问时，webpack-dev-server 默认会以 Invalid Host header 拒绝
config.devServer.allowedHosts = 'all';
// /api/* 转给本机的 :server（先 ./gradlew :server:run）；正式部署时页面由 :server 直接托管。
config.devServer.proxy = [
  { context: ['/api'], target: 'http://127.0.0.1:8123', changeOrigin: true }
];
// 静态站 CSP 不放开 'unsafe-eval'；开发模式默认 eval-* devtool 会被 CSP 拦截，改用 source-map。
if (config.mode === 'development') {
  config.devtool = 'source-map';
}
