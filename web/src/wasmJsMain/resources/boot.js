/*
 * 启动加载提示与脚本错误兜底（从 index.html 拆出以便启用不含 unsafe-inline 的严格 CSP）。
 */
(function () {
  'use strict';
  var loading = document.getElementById('appLoading');
  var text = document.getElementById('appLoadingText');
  var root = document.getElementById('composeApp');

  function done() {
    if (loading && loading.parentNode) loading.parentNode.removeChild(loading);
  }

  function fail(message) {
    if (text) text.textContent = message;
  }

  if (root) {
    new MutationObserver(function (_, observer) {
      if (root.querySelector('canvas')) {
        done();
        observer.disconnect();
      }
    }).observe(root, { childList: true, subtree: true });
  }

  if (typeof WebAssembly !== 'object') {
    fail('当前浏览器不支持 WebAssembly，请使用最新版 Chrome、Edge、Firefox 或 Safari。');
  }

  window.addEventListener(
    'error',
    function (event) {
      var target = event.target;
      if (target && target.tagName === 'SCRIPT' && /toolbox-web\.js(\?|$)/.test(target.src || '')) {
        fail('加载失败，请检查网络后刷新页面。');
      }
    },
    true
  );

  setTimeout(function () {
    if (loading && loading.parentNode) {
      fail('加载时间较长：网络较慢，或浏览器版本过旧（需要支持 WebAssembly GC 的最新版 Chrome、Edge、Firefox 或 Safari）。');
    }
  }, 20000);
})();
