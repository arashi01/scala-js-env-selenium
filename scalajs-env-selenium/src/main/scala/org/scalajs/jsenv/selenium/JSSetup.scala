package org.scalajs.jsenv.selenium

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

private[selenium] object JSSetup {
  def setupFile(enableCom: Boolean, args: List[String] = Nil,
                moduleLoadingStrategy: ModuleLoadStrategy = ModuleLoadStrategy.Auto,
                timeoutConfig: TimeoutConfig): Path = {
    val path = Files.createTempFile("scalajs-setup-", ".js")
    val contents = setupCode(enableCom, args, moduleLoadingStrategy, timeoutConfig).getBytes(StandardCharsets.UTF_8)
    Files.write(path, contents)
    path
  }

  private def setupCode(enableCom: Boolean, args: List[String],
                        moduleLoadingStrategy: ModuleLoadStrategy,
                        timeoutConfig: TimeoutConfig): String = {
    // Escape args for JS
    val argsArray = if (args.isEmpty) "[]" else {
      args.map(arg => "'" + Util.escapeJs(arg) + "'").mkString("[", ", ", "]")
    }

    val strategyConfig = moduleLoadingStrategy match {
      case ModuleLoadStrategy.Auto =>
        "{ type: 'auto' }"
      case ModuleLoadStrategy.WaitForLoad =>
        s"{ type: 'waitForLoad', timeout: ${timeoutConfig.moduleLoadWait} }"
      case ModuleLoadStrategy.Manual =>
        "{ type: 'manual' }"
    }

    s"""
       |(function() {
       |  var setupStatusTarget = (typeof window !== 'undefined') ? window :
       |    (typeof globalThis !== 'undefined' ? globalThis : this);
       |  try {
       |    // Setup process.argv emulation for Node.js compatibility
       |    if (typeof window !== 'undefined') {
       |      window.process = window.process || {};
       |      window.process.argv = ['node', 'script.js'].concat($argsArray);
       |      window.__SCALAJS_ARGS__ = $argsArray;
       |    }
       |
       |  // Buffers for console.log / console.error
       |  var consoleLog = [];
       |  var consoleError = [];
       |  // Completion token constant
       |  var COMPLETE_TOKEN = "::scalajs::complete::";
       |
       |  // Buffer for errors.
       |  var errors = [];
       |
       |  // Buffer for outgoing messages.
       |  var outMessages = [];
       |
       |  // Buffer for incoming messages (used if onMessage not initalized).
       |  var inMessages = [];
       |
       |  // Callback for incoming messages.
       |  var onMessage = null;
       |
       |  function captureConsole(fun, buf) {
       |    if (!fun) return fun;
       |    return function() {
       |      var strs = []
       |      for (var i = 0; i < arguments.length; ++i)
       |        strs.push(String(arguments[i]));
       |
       |      buf.push(strs.join(" "));
       |      return fun.apply(this, arguments);
       |    }
       |  }
       |
       |  console.log = captureConsole(console.log, consoleLog);
       |  console.error = captureConsole(console.error, consoleError);
       |
       |  window.addEventListener('error', function(e) {
       |    try {
       |      var msg = e && (e.message || '').toString();
       |      var st = e && e.error && e.error.stack;
       |      errors.push(st ? (msg + "\\n" + st) : msg);
       |    } catch (_) {
       |      errors.push(String(e && e.message || 'Unknown error'));
       |    }
       |  });
       |
       |  // Capture unhandled promise rejections as errors as well
       |  window.addEventListener('unhandledrejection', function(e) {
       |    try {
       |      var reason = e && e.reason;
       |      var msg = reason && (reason.message || reason.toString()) || 'Unhandled promise rejection';
       |      var st = reason && reason.stack;
       |      errors.push(st ? (msg + "\\n" + st) : msg);
       |    } catch (_) {
       |      // ignore
       |    }
       |  });
       |
       |  if ($enableCom) {
       |    this.scalajsCom = {
       |      init: function(onMsg) {
       |        onMessage = onMsg;
       |        window.setTimeout(function() {
       |          if (Array.isArray(inMessages)) {
       |            for (var i = 0; i < inMessages.length; ++i) onMessage(inMessages[i]);
       |          }
       |          inMessages = null;
       |        });
       |      },
       |      send: function(msg) { outMessages.push(msg); }
       |    }
       |  }
       |
       |  // Test completion support
       |  window.__jsenv = window.__jsenv || {};
       |  window.__jsenv.complete = false;
       |  window.__ScalaJSTestCompleted = function() {
       |    if (window.__jsenv.complete) return;
       |    try { window.__jsenv.complete = true; } catch (_) {}
       |    try { outMessages.push(COMPLETE_TOKEN); } catch (_) {}
       |  };
       |
       |  // Automatic completion heuristics (best-effort)
       |  (function() {
       |    var env = (typeof window.__SCALAJS_ENV__ === 'object' && window.__SCALAJS_ENV__) || {};
       |    var disableAuto = env['SCALAJS_SELENIUM_DISABLE_AUTOCOMPLETE'] === '1';
       |    var nativeSetTimeout = window.setTimeout ? window.setTimeout.bind(window) : function(cb) { return setTimeout(cb, 0); };
       |    var auto = {
       |      enabled: !disableAuto,
       |      pending: 0,
       |      idleTimer: null,
       |      intervals: typeof Set === 'function' ? new Set() : [],
       |      waitForLoad: false,
       |      completionDelay: 0
       |    };
       |
       |    if ($enableCom) {
       |      auto.enabled = false;
       |      auto.disabledReason = 'com-mode';
       |    }
       |
       |    function hasIntervals() {
       |      if (!auto.intervals) return false;
       |      if (typeof auto.intervals.size === 'number') return auto.intervals.size > 0;
       |      return auto.intervals.length > 0;
       |    }
       |
       |    function intervalsAdd(handle) {
       |      if (!auto.intervals) return;
       |      if (typeof auto.intervals.add === 'function') auto.intervals.add(handle);
       |      else if (auto.intervals.indexOf(handle) === -1) auto.intervals.push(handle);
       |    }
       |
       |    function intervalsDelete(handle) {
       |      if (!auto.intervals) return false;
       |      if (typeof auto.intervals.delete === 'function') {
       |        return auto.intervals.delete(handle);
       |      }
       |      var idx = auto.intervals.indexOf(handle);
       |      if (idx !== -1) {
       |        auto.intervals.splice(idx, 1);
       |        return true;
       |      }
       |      return false;
       |    }
       |
       |    function trackPending() {
       |      if (!auto.enabled) return;
       |      auto.pending += 1;
       |    }
       |
       |    function trackSettled() {
       |      if (!auto.enabled) return;
       |      if (auto.pending > 0) auto.pending -= 1;
       |      scheduleIdleCheck('pending');
       |    }
       |
       |    function scheduleIdleCheck(trigger) {
       |      if (!auto.enabled || window.__jsenv.complete) return;
       |      if (auto.idleTimer !== null) return;
       |      auto.idleTimer = nativeSetTimeout(function() {
       |        auto.idleTimer = null;
       |        attemptAutoCompletion(trigger);
       |      }, 0);
       |    }
       |
       |    function attemptAutoCompletion(trigger) {
       |      if (!auto.enabled || window.__jsenv.complete) return;
       |      if (auto.pending > 0) return;
       |      if (auto.waitForLoad) return;  // Wait for load event
       |      if (hasIntervals()) return;
       |      
       |      // Apply completion delay if configured
       |      if (auto.completionDelay && auto.completionDelay > 0) {
       |        var delay = auto.completionDelay;
       |        auto.completionDelay = 0;  // Only delay once
       |        nativeSetTimeout(function() {
       |          attemptAutoCompletion(trigger + '-delayed');
       |        }, delay);
       |        return;
       |      }
       |      
       |      window.__jsenv.completeReason = trigger || 'auto';
       |      window.__ScalaJSTestCompleted();
       |    }
       |
       |    function wrapCallback(cb, onFinally) {
       |      return function() {
       |        try {
       |          if (typeof cb === 'function') {
       |            return cb.apply(this, arguments);
       |          } else if (cb !== undefined) {
       |            return (0, eval)(String(cb));
       |          }
       |        } finally {
       |          onFinally();
       |        }
       |      };
       |    }
       |
       |    window.__jsenv.auto = auto;
       |    window.__jsenv.disableAutoCompletion = function(reason) {
       |      auto.enabled = false;
       |      auto.disabledReason = reason || 'manual';
       |    };
       |    window.__jsenv.enableAutoCompletion = function() {
       |      auto.enabled = true;
       |      delete auto.disabledReason;
       |      scheduleIdleCheck('manual-enable');
       |    };
       |    window.__jsenv.autoStatus = function() {
       |      return {
       |        pending: auto.pending,
       |        intervals: hasIntervals() ? (typeof auto.intervals.size === 'number' ? auto.intervals.size : auto.intervals.length) : 0,
       |        enabled: !!auto.enabled,
       |        disabledReason: auto.disabledReason || null
       |      };
       |    };
       |
       |    // Module loading strategy configuration
       |    var moduleStrategy = $strategyConfig;
       |    
       |    // Manual completion control API
       |    window.__jsenv.completeNow = function() {
       |      if (!window.__jsenv.complete) {
       |        window.__jsenv.completeReason = 'manual-immediate';
       |        window.__ScalaJSTestCompleted();
       |      }
       |    };
       |    
       |    window.__jsenv.manualCompletion = function() {
       |      // Disable auto-completion when this is called
       |      auto.enabled = false;
       |      auto.disabledReason = 'manual-completion-requested';
       |      
       |      // Return a completion function the test can call
       |      return function complete() {
       |        if (!window.__jsenv.complete) {
       |          window.__jsenv.completeReason = 'manual';
       |          window.__ScalaJSTestCompleted();
       |        }
       |      };
       |    };
       |    
       |    window.__jsenv.waitBeforeCompletion = function(delayOrPromise) {
       |      if (!auto.enabled) return Promise.resolve();
       |      
       |      // Disable auto-completion temporarily
       |      auto.enabled = false;
       |      auto.disabledReason = 'waiting-for-async';
       |      
       |      var promise;
       |      if (typeof delayOrPromise === 'number') {
       |        // It's a timeout in milliseconds
       |        promise = new Promise(function(resolve) {
       |          nativeSetTimeout(resolve, delayOrPromise);
       |        });
       |      } else if (delayOrPromise && typeof delayOrPromise.then === 'function') {
       |        // It's already a promise
       |        promise = delayOrPromise;
       |      } else {
       |        // No delay specified, resolve immediately
       |        promise = Promise.resolve();
       |      }
       |      
       |      return promise.then(function(result) {
       |        // Re-enable and trigger completion check
       |        auto.enabled = true;
       |        delete auto.disabledReason;
       |        scheduleIdleCheck('wait-complete');
       |        return result;
       |      }, function(error) {
       |        // Also re-enable on error
       |        auto.enabled = true;
       |        delete auto.disabledReason;
       |        scheduleIdleCheck('wait-error');
       |        throw error;
       |      });
       |    };
       |    
       |    // Apply strategy-specific setup
       |    if (moduleStrategy.type === 'waitForLoad') {
       |      auto.waitForLoad = true;
       |      var loadTimeoutSeconds = moduleStrategy.timeout || 30;
       |      var loadTimeoutHandle = null;
       |      
       |      // Set up load event listener
       |      var loadHandler = function() {
       |        if (loadTimeoutHandle) {
       |          clearTimeout(loadTimeoutHandle);
       |          loadTimeoutHandle = null;
       |        }
       |        auto.waitForLoad = false;
       |        scheduleIdleCheck('load-complete');
       |      };
       |      
       |      window.addEventListener('load', loadHandler, { once: true });
       |      
       |      // Set up timeout to fail if load doesn't occur
       |      loadTimeoutHandle = setTimeout(function() {
       |        if (auto.waitForLoad) {
       |          // Remove the load listener since we're timing out
       |          window.removeEventListener('load', loadHandler);
       |          auto.waitForLoad = false;
       |          
       |          // Record timeout error
       |          var timeoutError = new Error(
       |            'WaitForLoad strategy timeout: window.load event did not fire within ' + 
       |            loadTimeoutSeconds + ' seconds. This usually indicates slow or blocked resource loading.'
       |          );
       |          timeoutError.name = 'WaitForLoadTimeoutError';
       |          errors.push(timeoutError);
       |          
       |          // Trigger completion to report the error
       |          scheduleIdleCheck('load-timeout');
       |        }
       |      }, loadTimeoutSeconds * 1000);
       |      
       |    } else if (moduleStrategy.type === 'manual') {
       |      auto.enabled = false;
       |      auto.disabledReason = 'manual-strategy';
       |    }
       |
       |    if (!auto.enabled) {
       |      return;
       |    }
       |
       |    var originalSetTimeout = window.setTimeout;
       |    var originalClearTimeout = window.clearTimeout;
       |    var timeoutStore = typeof Set === 'function' ? new Set() : [];
       |
       |    window.setTimeout = function() {
       |      var args = Array.prototype.slice.call(arguments);
       |      var handle;
       |      trackPending();
       |      var wrapped = wrapCallback(args[0], function() {
       |        if (timeoutStore && typeof timeoutStore.delete === 'function') {
       |          timeoutStore.delete(handle);
       |        } else if (timeoutStore) {
       |          var idx = timeoutStore.indexOf(handle);
       |          if (idx !== -1) timeoutStore.splice(idx, 1);
       |        }
       |        trackSettled();
       |      });
       |      args[0] = wrapped;
       |      handle = originalSetTimeout.apply(this, args);
       |      if (timeoutStore && typeof timeoutStore.add === 'function') timeoutStore.add(handle);
       |      else if (timeoutStore) timeoutStore.push(handle);
       |      return handle;
       |    };
       |
       |    window.clearTimeout = function(handle) {
       |      var removed = false;
       |      if (timeoutStore && typeof timeoutStore.delete === 'function') {
       |        removed = timeoutStore.delete(handle);
       |      } else if (timeoutStore) {
       |        var idx = timeoutStore.indexOf(handle);
       |        if (idx !== -1) {
       |          timeoutStore.splice(idx, 1);
       |          removed = true;
       |        }
       |      }
       |      if (removed) {
       |        trackSettled();
       |      }
       |      return originalClearTimeout.call(this, handle);
       |    };
       |
       |    var originalSetInterval = window.setInterval;
       |    var originalClearInterval = window.clearInterval;
       |    if (typeof originalSetInterval === 'function' && typeof originalClearInterval === 'function') {
       |      window.setInterval = function() {
       |        var args = Array.prototype.slice.call(arguments);
       |        args[0] = wrapCallback(args[0], function() { scheduleIdleCheck('interval'); });
       |        var id = originalSetInterval.apply(this, args);
       |        intervalsAdd(id);
       |        return id;
       |      };
       |      window.clearInterval = function(handle) {
       |        if (intervalsDelete(handle)) {
       |          scheduleIdleCheck('interval');
       |        }
       |        return originalClearInterval.call(this, handle);
       |      };
       |    }
       |
       |    var originalRAF = window.requestAnimationFrame;
       |    var originalCancelRAF = window.cancelAnimationFrame || window.cancelRequestAnimationFrame;
       |    if (typeof originalRAF === 'function') {
       |      window.requestAnimationFrame = function(cb) {
       |        trackPending();
       |        return originalRAF.call(this, wrapCallback(cb, trackSettled));
       |      };
       |      if (typeof originalCancelRAF === 'function') {
       |        window.cancelAnimationFrame = function(id) {
       |          trackSettled();
       |          return originalCancelRAF.call(this, id);
       |        };
       |      }
       |    }
       |
       |    var originalQueueMicrotask = window.queueMicrotask;
       |    if (typeof originalQueueMicrotask === 'function') {
       |      window.queueMicrotask = function(cb) {
       |        trackPending();
       |        return originalQueueMicrotask.call(this, wrapCallback(cb, trackSettled));
       |      };
       |    }
       |
       |
       |    var PromiseCtor = window.Promise;
       |    var originalThen = PromiseCtor && typeof PromiseCtor.prototype.then === 'function' ? PromiseCtor.prototype.then : null;
       |    var attachSettlement = function(promise) {
       |      if (!originalThen) return;
       |      originalThen.call(promise, trackSettled, trackSettled);
       |    };
       |    if (PromiseCtor && originalThen) {
       |      PromiseCtor.prototype.then = function(onFulfilled, onRejected) {
       |        var result = originalThen.call(this, onFulfilled, onRejected);
       |        if (result && typeof result.then === 'function') {
       |          trackPending();
       |          attachSettlement(result);
       |        }
       |        return result;
       |      };
       |    }
       |
       |    if (typeof window.fetch === 'function') {
       |      var originalFetch = window.fetch;
       |      window.fetch = function() {
       |        var res = originalFetch.apply(this, arguments);
       |        if (res && typeof res.then === 'function') {
       |          trackPending();
       |          attachSettlement(res);
       |        }
       |        return res;
       |      };
       |    }
       |
       |    if (typeof window.XMLHttpRequest === 'function') {
       |      var NativeXHR = window.XMLHttpRequest;
       |      window.XMLHttpRequest = function() {
       |        var xhr = new NativeXHR();
       |        var inFlight = false;
       |        var finalize = function() {
       |          if (inFlight) {
       |            inFlight = false;
       |            trackSettled();
       |          }
       |        };
       |        if (xhr.addEventListener) {
       |          xhr.addEventListener('loadend', finalize);
       |        } else {
       |          var originalReady = xhr.onreadystatechange;
       |          xhr.onreadystatechange = function() {
       |            if (typeof originalReady === 'function') {
       |              originalReady.apply(this, arguments);
       |            }
       |            if (xhr.readyState === 4) {
       |              finalize();
       |            }
       |          };
       |        }
       |        var originalSend = xhr.send;
       |        xhr.send = function() {
       |          if (!inFlight) {
       |            inFlight = true;
       |            trackPending();
       |          }
       |          try {
       |            return originalSend.apply(this, arguments);
       |          } catch (err) {
       |            finalize();
       |            throw err;
       |          }
       |        };
       |        return xhr;
       |      };
       |      window.XMLHttpRequest.prototype = NativeXHR.prototype;
       |    }
       |
       |    document.addEventListener('DOMContentLoaded', function() {
       |      scheduleIdleCheck('domcontentloaded');
       |    }, { once: true });
       |    window.addEventListener('load', function() {
       |      scheduleIdleCheck('load');
       |    }, { once: true });
       |    scheduleIdleCheck('bootstrap');
       |  })();
       |
       |  this.scalajsSeleniumInternalInterface = {
       |    fetch: function() {
       |      var res = {
       |        consoleLog: consoleLog.slice(),
       |        consoleError: consoleError.slice(),
       |        errors: errors.slice(),
       |        msgs: outMessages.slice()
       |      };
       |
       |      consoleLog.length = 0;
       |      consoleError.length = 0;
       |      errors.length = 0;
       |      outMessages.length = 0;
       |
       |      return res;
       |    },
       |    send: function(msg) {
       |      if (inMessages !== null) inMessages.push(msg);
       |      else onMessage(msg);
       |    }
       |  };
       |
       |  setupStatusTarget.__seleniumSetupStatus = { ok: true };
       |} catch (err) {
       |  var message = err && (err.stack || err.message) ? (err.stack || err.message) : String(err);
       |  setupStatusTarget.__seleniumSetupStatus = { ok: false, error: message };
       |  throw err;
       |}
       |}).call(this)
    """.stripMargin
  }

}
