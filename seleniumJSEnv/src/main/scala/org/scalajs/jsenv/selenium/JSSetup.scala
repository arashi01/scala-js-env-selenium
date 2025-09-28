package org.scalajs.jsenv.selenium

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

private[selenium] object JSSetup {
  def setupFile(enableCom: Boolean, args: List[String] = Nil): Path = {
    val path = Files.createTempFile("scalajs-setup-", ".js")
    val contents = setupCode(enableCom, args).getBytes(StandardCharsets.UTF_8)
    Files.write(path, contents)
    path
  }

  private def setupCode(enableCom: Boolean, args: List[String]): String = {
    // Escape args for JS
    val argsArray = if (args.isEmpty) "[]" else {
      args.map(arg => "'" + Util.escapeJs(arg) + "'").mkString("[", ", ", "]")
    }

    s"""
       |(function() {
       |  // Setup process.argv emulation for Node.js compatibility
       |  if (typeof window !== 'undefined') {
       |    window.process = window.process || {};
       |    window.process.argv = ['node', 'script.js'].concat($argsArray);
       |    window.__SCALAJS_ARGS__ = $argsArray;
       |  }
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
       |  window.__jsenv = { complete: false };
       |  window.__ScalaJSTestCompleted = function() {
       |    try { window.__jsenv.complete = true; } catch (_) {}
       |    try { outMessages.push(COMPLETE_TOKEN); } catch (_) {}
       |  };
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
       |}).call(this)
    """.stripMargin
  }

}
