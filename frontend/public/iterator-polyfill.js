/*
 * ES2025 Iterator helpers 兼容垫片（旧 Android System WebView < 122）。
 *
 * 部分依赖的 vendor chunk 在模块初始化阶段直接访问 Iterator.prototype.join，
 * 而 Android 12 系统 WebView 110 等环境没有全局 Iterator，会抛
 * ReferenceError: Iterator is not defined 导致整个前端 SPA 无法挂载。
 * 本文件为同源普通脚本（CSP script-src 'self' 允许），必须在所有 type="module"
 * 入口之前同步加载；新版浏览器已有完整实现时直接跳过。
 */
(function () {
  'use strict';
  function toIterator(obj) {
    if (obj == null || typeof obj[Symbol.iterator] !== 'function') {
      throw new TypeError('Object is not iterable');
    }
    var it = obj[Symbol.iterator]();
    if (it == null || typeof it.next !== 'function') {
      throw new TypeError('Result of the Symbol.iterator method is not an object');
    }
    return it;
  }
  function from(obj) {
    if (obj != null && typeof obj.next === 'function') return obj;
    var it = toIterator(obj);
    return {
      next: function () { return it.next(); },
      [Symbol.iterator]: function () { return this; },
    };
  }
  function installHelpers(Proto) {
    if (typeof Proto.join !== 'function') {
      Proto.join = function (sep) { return Array.from(this).join(sep === undefined ? ',' : String(sep)); };
    }
    if (typeof Proto.toArray !== 'function') {
      Proto.toArray = function () { return Array.from(this); };
    }
    if (typeof Proto.forEach !== 'function') {
      Proto.forEach = function (fn) {
        var it = from(this), r, i = 0;
        while (!(r = it.next()).done) fn(r.value, i++);
      };
    }
    if (typeof Proto.map !== 'function') {
      Proto.map = function (fn) {
        var self = this;
        return from((function* () {
          var it = from(self), r, i = 0;
          while (!(r = it.next()).done) yield fn(r.value, i++);
        })());
      };
    }
    if (typeof Proto.filter !== 'function') {
      Proto.filter = function (fn) {
        var self = this;
        return from((function* () {
          var it = from(self), r, i = 0;
          while (!(r = it.next()).done) { if (fn(r.value, i++)) yield r.value; }
        })());
      };
    }
    if (typeof Proto.take !== 'function') {
      Proto.take = function (n) {
        var self = this;
        return from((function* () {
          var it = from(self), r, k = 0;
          while (k++ < n && !(r = it.next()).done) yield r.value;
        })());
      };
    }
    if (typeof Proto.drop !== 'function') {
      Proto.drop = function (n) {
        var self = this;
        return from((function* () {
          var it = from(self), r, k = 0;
          while (!(r = it.next()).done) if (k++ >= n) yield r.value;
        })());
      };
    }
    if (typeof Proto.flatMap !== 'function') {
      Proto.flatMap = function (fn) {
        var self = this;
        return from((function* () {
          var it = from(self), r, i = 0;
          while (!(r = it.next()).done) yield* fn(r.value, i++);
        })());
      };
    }
    if (typeof Proto.reduce !== 'function') {
      Proto.reduce = function (fn, init) {
        var it = from(this), r, acc = init, has = arguments.length > 1, i = 0;
        while (!(r = it.next()).done) {
          if (!has) { acc = r.value; has = true; } else acc = fn(acc, r.value, i);
          i++;
        }
        if (!has) throw new TypeError('Reduce of empty iterator with no initial value');
        return acc;
      };
    }
    if (typeof Proto.some !== 'function') {
      Proto.some = function (fn) {
        var it = from(this), r, i = 0;
        while (!(r = it.next()).done) if (fn(r.value, i++)) return true;
        return false;
      };
    }
    if (typeof Proto.every !== 'function') {
      Proto.every = function (fn) {
        var it = from(this), r, i = 0;
        while (!(r = it.next()).done) if (!fn(r.value, i++)) return false;
        return true;
      };
    }
    if (typeof Proto.find !== 'function') {
      Proto.find = function (fn) {
        var it = from(this), r, i = 0;
        while (!(r = it.next()).done) if (fn(r.value, i++)) return r.value;
      };
    }
  }

  if (typeof Iterator === 'undefined') {
    function IteratorPolyfill() {}
    var P = IteratorPolyfill.prototype;
    P[Symbol.iterator] = function () { return this; };
    P.next = function () { return { value: undefined, done: true }; };
    Object.defineProperty(P, Symbol.toStringTag, { value: 'Iterator' });
    installHelpers(P);
    IteratorPolyfill.from = from;
    window.Iterator = IteratorPolyfill;
  } else {
    installHelpers(Iterator.prototype);
    if (typeof Iterator.from !== 'function') Iterator.from = from;
  }
})();
