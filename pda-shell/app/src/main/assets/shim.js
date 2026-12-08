/*
 * ERP PDA 壳 · 网页侧垫片
 * 由壳在 onPageFinished 时注入，把原生桥包装成 Promise 友好的 window.PdaScale。
 * 只传原始帧，解析交给页面自己的 parser（与 PC 端同一套规则）。
 */
(function () {
  if (window.PdaScale) {
    return;
  }

  var native = window.PdaScaleNative;
  var state = {
    connected: false,
    name: '',
    address: '',
    error: '',
    lastFrame: '',
    ts: 0
  };
  var readingCbs = [];
  var stateCbs = [];
  var pendingConnect = null;

  function copy(obj) {
    return JSON.parse(JSON.stringify(obj));
  }

  function safeCall(fn, fallback) {
    try {
      return fn();
    } catch (e) {
      return fallback;
    }
  }

  /* 原生 → 网页 */
  window.__pdaScaleNativeEmit = function (kind, payload) {
    if (kind === 'frame') {
      for (var i = 0; i < readingCbs.length; i++) {
        try {
          readingCbs[i](payload.frame, payload.ts);
        } catch (e) {
          /* 单个回调异常不影响其他订阅者 */
        }
      }
      return;
    }
    if (kind !== 'state') {
      return;
    }
    for (var key in payload) {
      if (Object.prototype.hasOwnProperty.call(payload, key)) {
        state[key] = payload[key];
      }
    }
    for (var j = 0; j < stateCbs.length; j++) {
      try {
        stateCbs[j](copy(state));
      } catch (e) {
        /* 忽略 */
      }
    }
    if (pendingConnect) {
      if (state.connected) {
        var resolved = pendingConnect;
        pendingConnect = null;
        resolved.resolve({ name: state.name, address: state.address });
      } else if (state.error) {
        var failed = pendingConnect;
        pendingConnect = null;
        failed.reject(new Error(state.error));
      }
    }
  };

  window.PdaScale = {
    version: '1.0',

    get available() {
      return !!native;
    },

    listDevices: function () {
      var raw = safeCall(function () {
        return native.listDevices();
      }, '[]');
      try {
        return JSON.parse(raw || '[]');
      } catch (e) {
        return [];
      }
    },

    connect: function (address) {
      return new Promise(function (resolve, reject) {
        if (!native) {
          reject(new Error('当前页面不在壳内运行，无法连接电子秤'));
          return;
        }
        var raw = safeCall(function () {
          return native.connect(address || '');
        }, '{}');
        var result = {};
        try {
          result = JSON.parse(raw || '{}');
        } catch (e) {
          result = {};
        }
        if (result && result.error) {
          reject(new Error(result.error));
          return;
        }
        pendingConnect = { resolve: resolve, reject: reject };
        setTimeout(function () {
          if (pendingConnect === null) {
            return;
          }
          var timedOut = pendingConnect;
          pendingConnect = null;
          timedOut.reject(new Error('连接超时，请确认秤已开机并在范围内'));
        }, 15000);
      });
    },

    disconnect: function () {
      safeCall(function () {
        native.disconnect();
      }, null);
    },

    sendCommand: function (command) {
      var raw = safeCall(function () {
        return native.sendCommand(command);
      }, '{"ok":false}');
      try {
        return JSON.parse(raw || '{}');
      } catch (e) {
        return { ok: false };
      }
    },

    getState: function () {
      return copy(state);
    },

    onReading: function (callback) {
      readingCbs.push(callback);
      return function () {
        var index = readingCbs.indexOf(callback);
        if (index >= 0) {
          readingCbs.splice(index, 1);
        }
      };
    },

    onStateChange: function (callback) {
      stateCbs.push(callback);
      return function () {
        var index = stateCbs.indexOf(callback);
        if (index >= 0) {
          stateCbs.splice(index, 1);
        }
      };
    }
  };
})();

/*
 * 打印垫片
 * Android WebView 不支持 window.print()，window.open 也会返回 null，
 * 页面里"弹窗写 HTML → printWindow.print()"这条链路在壳内必然失败。
 * 这里接管两者，统一交给原生打印框架（系统打印对话框）。
 */
(function () {
  var native = window.PdaPrintNative;
  if (!native) {
    return;
  }

  function parse(raw) {
    try {
      return JSON.parse(raw || '{}');
    } catch (e) {
      return { ok: false, error: '打印返回格式异常' };
    }
  }

  function printHtml(html, jobName) {
    try {
      return parse(native.printHtml(html, jobName || '标签打印'));
    } catch (e) {
      return { ok: false, error: String(e && e.message ? e.message : e) };
    }
  }

  function printPage() {
    try {
      return parse(native.printPage());
    } catch (e) {
      return { ok: false, error: String(e && e.message ? e.message : e) };
    }
  }

  var originalOpen = window.open;
  window.open = function (url, name, features) {
    // 非空白弹窗保持原行为（壳内通常返回 null，与之前一致）
    if (url && url !== 'about:blank' && url !== '') {
      try {
        return originalOpen ? originalOpen.call(window, url, name, features) : null;
      } catch (e) {
        return null;
      }
    }

    // 空白弹窗：接管为内存缓冲，print() 直接走原生打印
    var buffer = '';
    var closed = false;
    var proxy = {
      document: {
        open: function () {
          buffer = '';
        },
        write: function (text) {
          buffer += String(text == null ? '' : text);
        },
        writeln: function (text) {
          buffer += String(text == null ? '' : text) + '\n';
        },
        close: function () {
          /* 内容已在 buffer 中 */
        }
      },
      focus: function () {
        /* 壳内无独立窗口 */
      },
      blur: function () {
        /* 忽略 */
      },
      close: function () {
        closed = true;
      },
      print: function () {
        printHtml(buffer, (document.title || '标签打印'));
      }
    };
    try {
      Object.defineProperty(proxy, 'closed', {
        get: function () {
          return closed;
        }
      });
    } catch (e) {
      /* 老内核不支持 defineProperty 时忽略 */
    }
    return proxy;
  };

  window.print = function () {
    printPage();
  };

  window.PdaPrint = {
    available: true,
    printHtml: printHtml,
    printPage: printPage
  };
})();

