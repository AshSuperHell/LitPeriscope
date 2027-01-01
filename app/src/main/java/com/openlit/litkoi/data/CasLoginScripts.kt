package com.openlit.litkoi.data

import org.json.JSONObject

internal object CasLoginScripts {

    private const val CAS_HOST = "ids.lit.edu.cn"

    fun buildCasScript(account: String, password: String, alreadySubmitted: Boolean, token: String): String {
    val tokenJson = JSONObject.quote(token)
    val accJson = JSONObject.quote(account)
    val pwdJson = JSONObject.quote(password)
    return """
        (function(){
          var __litkoiToken = $tokenJson;
          if(location.protocol!=='https:' || location.hostname!=='$CAS_HOST' || location.port) return;
          try {
          if (window.__litkoiAutoBusy) return;
          var u = document.querySelector('#username');
          var p = document.querySelector('#password');
          var errEl = document.querySelector('#error');
          var errText = errEl ? (errEl.innerText || errEl.textContent || '').trim() : '';
          var bodyText = document.body ? (document.body.innerText || '') : '';
          var codeInput = document.querySelector('#codeInput, input[name="dynamicCode"], input[name="code"]');

          if (!u && !p) {
            if (codeInput || bodyText.indexOf('动态') >= 0 || bodyText.indexOf('验证码验证') >= 0 || document.title.indexOf('验证') >= 0) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'dynamic_code', '需要企业微信动态验证码');
            } else {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'unexpected_dom', '页面未出现账号输入框：' + (document.title || '未知页面'));
            }
            return;
          }

          if (errText) {
            if (errText.indexOf('密码') >= 0 || errText.indexOf('用户名') >= 0 || errText.indexOf('不存在') >= 0 || errText.indexOf('锁定') >= 0 || errText.indexOf('冻结') >= 0) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'bad_credentials', errText);
              return;
            }
            if ($alreadySubmitted) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'cas_error', errText);
              return;
            }
          } else if ($alreadySubmitted) {
            if (codeInput || bodyText.indexOf('动态') >= 0) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'dynamic_code', '需要企业微信动态验证码');
            } else {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'cas_reload', '提交后仍停留在登录页');
            }
            return;
          }

          window.__litkoiAutoBusy = true;
          window.__litkoiSliderAttempt = 0;
          window.__litkoiDragMode = '';
          window.__litkoiFormSent = false;
          window.__litkoiLastBgSrc = '';
          window.__litkoiNeedNewImg = false;
          window.__litkoiRefreshClicked = false;

          function startFlow() {
            // 页面默认停在「微信登录」二维码，账号表单和滑块都在隐藏容器里；先切到「账号登录」。
            var tabs = document.querySelectorAll('.category ul li');
            var accountTab = null;
            for (var i = 0; i < tabs.length; i++) {
              var tabText = tabs[i].textContent || '';
              if (tabText.indexOf('账号') >= 0 || tabText.indexOf('密码') >= 0) { accountTab = tabs[i]; break; }
            }
            if (!accountTab && tabs.length > 1) accountTab = tabs[1];
            if (accountTab && accountTab.className.indexOf('active') < 0) {
              accountTab.click();
              LitkoiCasBridge.onLog(__litkoiToken, 'switch account tab');
            }
            u.value = $accJson;
            u.dispatchEvent(new Event('input', {bubbles: true}));
            p.value = $pwdJson;
            p.dispatchEvent(new Event('input', {bubbles: true}));

            var form = document.querySelector('#form') || document.querySelector('form');
            if (form && !form.__litkoiSubmitHooked) {
              form.__litkoiSubmitHooked = true;
              var markSub = function() {
                if (window.__litkoiFormSent) return;
                window.__litkoiFormSent = true;
                LitkoiCasBridge.onSubmitted(__litkoiToken);
              };
              form.addEventListener('submit', markSub, true);
              if (typeof form.submit === 'function') {
                var origSubmit = form.submit.bind(form);
                form.submit = function() {
                  markSub();
                  return origSubmit();
                };
              }
            }

            var loginBtn = document.querySelector('#login');
            if (!loginBtn) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'no_login_btn', '未找到登录按钮');
              return;
            }
            loginBtn.click();
            waitForCaptcha(0);
          }

          function waitForFingerprint(tries) {
            var fp = document.querySelector('#browserFingerprint');
            if ((fp && fp.value) || tries >= 18) {
              startFlow();
              return;
            }
            setTimeout(function(){ waitForFingerprint(tries + 1); }, 100);
          }

          function captureImgDataUrl(img) {
            var c = document.createElement('canvas');
            c.width = img.naturalWidth;
            c.height = img.naturalHeight;
            var ctx = c.getContext('2d');
            ctx.drawImage(img, 0, 0);
            return c.toDataURL('image/png');
          }

          // HTML <canvas> 默认自带 300x150，未真正绘制或隐藏时必须回退到 bgImg，否则会采出全透明空画布导致 dx=0
          function canvasHasImage(c) {
            if (!c || !c.width || !c.height || c.width < 120 || c.height < 60) return false;
            var st = window.getComputedStyle ? getComputedStyle(c) : null;
            if (st && (st.display === 'none' || st.visibility === 'hidden')) return false;
            try {
              var ctx = c.getContext('2d');
              if (!ctx) return false;
              var sw = Math.min(c.width, 64), sh = Math.min(c.height, 64);
              var sx = Math.floor((c.width - sw) / 2), sy = Math.floor((c.height - sh) / 2);
              var data = ctx.getImageData(sx, sy, sw, sh).data;
              var minL = 255, maxL = 0, visible = 0;
              for (var i = 0; i < data.length; i += 16) {
                if (data[i + 3] > 10) {
                  visible++;
                  var l = 0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2];
                  if (l < minL) minL = l;
                  if (l > maxL) maxL = l;
                }
              }
              return visible >= 8 && (maxL - minL) >= 4;
            } catch (e) {
              return false;
            }
          }

          function waitForCaptcha(tries) {
            if (window.__litkoiFormSent) return;
            var bgImg = document.querySelector('#tianai-captcha-slider-bg-img');
            var moveImg = document.querySelector('#tianai-captcha-slider-move-img');
            var btn = document.querySelector('#tianai-captcha-slider-move-btn');
            if (bgImg && moveImg && btn && bgImg.complete && moveImg.complete && bgImg.naturalWidth > 0 && moveImg.naturalWidth > 0) {
              if (window.__litkoiNeedNewImg && window.__litkoiLastBgSrc && bgImg.src === window.__litkoiLastBgSrc) {
                if (tries === 3 && !window.__litkoiRefreshClicked) {
                  window.__litkoiRefreshClicked = true;
                  var rBtn = document.querySelector('#tianai-captcha-slider-refresh-btn');
                  if (rBtn) rBtn.click();
                }
                if (tries < 30) {
                  setTimeout(function(){ waitForCaptcha(tries + 1); }, 180);
                  return;
                }
              }
              window.__litkoiNeedNewImg = false;
              window.__litkoiRefreshClicked = false;
              window.__litkoiLastBgSrc = bgImg.src;
              var canvas = document.querySelector('#tianai-captcha-slider-bg-canvas');
              var needShuffleWait = canvasHasImage(canvas) || (window.currentCaptcha && window.currentCaptcha.currentCaptchaData && bgImg.src);
              setTimeout(function(){
                try {
                  if (window.__litkoiFormSent) return;
                  var cNow = document.querySelector('#tianai-captcha-slider-bg-canvas');
                  var useCanvas = canvasHasImage(cNow);
                  var bgDataUrl = useCanvas ? cNow.toDataURL('image/png') : captureImgDataUrl(bgImg);
                  var tplDataUrl = captureImgDataUrl(moveImg);
                  var bgRectW = bgImg.getBoundingClientRect().width;
                  var canvasRectW = cNow ? cNow.getBoundingClientRect().width : 0;
                  var wrap = document.querySelector('#tianai-captcha .content, #tianai-captcha-slider-bg-div, #tianai-captcha');
                  var wrapW = wrap ? wrap.getBoundingClientRect().width : 0;
                  var dispW = Math.round(bgRectW || canvasRectW || wrapW || bgImg.width || 300);
                  var meta = 'src=' + (useCanvas ? 'canvas(' + cNow.width + 'x' + cNow.height + ')' : 'img') +
                    ' nat=' + bgImg.naturalWidth + 'x' + bgImg.naturalHeight +
                    ' tpl=' + moveImg.naturalWidth + 'x' + moveImg.naturalHeight +
                    ' dispW=' + dispW;
                  LitkoiCasBridge.solveSlider(__litkoiToken, bgDataUrl, tplDataUrl, dispW, meta);
                } catch (e) {
                  LitkoiCasBridge.onBlocked(__litkoiToken, 'capture_failed', String(e));
                }
              }, needShuffleWait ? 420 : 120);
              return;
            }
            if (tries >= 60) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'captcha_timeout', '滑块弹窗未加载');
              return;
            }
            setTimeout(function(){ waitForCaptcha(tries + 1); }, 180);
          }

          window.__litkoiRetryOrFail = function(reason) {
            window.__litkoiSliderAttempt++;
            if (window.__litkoiSliderAttempt >= 4) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'slider_failed', reason || '滑块验证失败');
              return;
            }
            window.__litkoiNeedNewImg = true;
            window.__litkoiRefreshClicked = true;
            var refreshBtn = document.querySelector('#tianai-captcha-slider-refresh-btn');
            if (refreshBtn) refreshBtn.click();
            setTimeout(function(){ waitForCaptcha(0); }, 500);
          };

          window.__litkoiDragSlider = function(moveX) {
            try {
              var btn = document.querySelector('#tianai-captcha-slider-move-btn');
              if (!btn) {
                LitkoiCasBridge.onBlocked(__litkoiToken, 'no_slider_btn', '未找到滑块按钮');
                return;
              }
              var rect = btn.getBoundingClientRect();
              var startX = Math.round(rect.left + rect.width / 2);
              var startY = Math.round(rect.top + rect.height / 2);

              function buildTrack(dist) {
                var steps = 22 + Math.floor(Math.random() * 13);
                var duration = 460 + Math.floor(Math.random() * 260);
                var easePow = 1.9 + Math.random() * 0.7;
                var hasOvershoot = dist >= 40 && Math.random() < 0.6;
                var overshoot = hasOvershoot ? (2 + Math.floor(Math.random() * 4)) : 0;
                var yFreq = 1.5 + Math.random() * 2.5;
                var yPhase = Math.random() * Math.PI * 2;
                var yAmp = 1.0 + Math.random() * 1.8;
                var yDrift = (Math.random() - 0.5) * 3.0;
                var avgDt = duration / steps;
                var pts = [];
                for (var i = 1; i <= steps; i++) {
                  var p = i / steps;
                  var x;
                  if (i === steps) {
                    x = Math.round(startX + dist);
                  } else if (hasOvershoot && p > 0.78) {
                    if (p < 0.88) {
                      var sub = (p - 0.78) / 0.10;
                      var base = 1 - Math.pow(1 - p, easePow);
                      x = Math.round(startX + dist * base + overshoot * sub);
                    } else {
                      var back = (p - 0.88) / 0.12;
                      x = Math.round(startX + dist + overshoot * (1 - back));
                    }
                  } else {
                    var eased = 1 - Math.pow(1 - p, easePow);
                    x = Math.round(startX + dist * eased);
                  }
                  var jitterY = i < steps
                    ? Math.round(Math.sin(p * Math.PI * yFreq + yPhase) * yAmp + yDrift * p + (Math.random() - 0.5) * 1.6)
                    : 0;
                  var dt = Math.max(8, Math.round(avgDt * (0.75 + Math.random() * 0.55)));
                  pts.push({ x: x, y: startY + jitterY, dt: dt });
                }
                return { pts: pts, duration: duration };
              }

              var trackPlan = buildTrack(moveX);
              var track = trackPlan.pts;
              var releaseDelay = 60 + Math.floor(Math.random() * 81);

              function fireTouch(type, x, y) {
                var touch = new Touch({
                  identifier: 1, target: btn, clientX: x, clientY: y, pageX: x, pageY: y
                });
                var active = type === 'touchend' ? [] : [touch];
                var targetEl = type === 'touchstart' ? btn : window;
                targetEl.dispatchEvent(new TouchEvent(type, {
                  bubbles: true, cancelable: true, view: window,
                  touches: active, targetTouches: active, changedTouches: [touch]
                }));
              }

              function runTouchDrag() {
                try {
                  var tPlan = buildTrack(moveX);
                  var tTrack = tPlan.pts;
                  var tIdx = 0;
                  fireTouch('touchstart', startX, startY);
                  function tTick() {
                    try {
                      var pt = tTrack[tIdx];
                      fireTouch('touchmove', pt.x, pt.y);
                      tIdx++;
                      if (tIdx < tTrack.length) {
                        setTimeout(tTick, tTrack[tIdx].dt);
                      } else {
                        setTimeout(function(){
                          try {
                            fireTouch('touchend', startX + moveX, startY);
                            setTimeout(function(){ pollAfterDrag(0); }, 240);
                          } catch (e) {
                            LitkoiCasBridge.onBlocked(__litkoiToken, 'js_drag_error', String(e));
                          }
                        }, 60 + Math.floor(Math.random() * 81));
                      }
                    } catch (e) {
                      LitkoiCasBridge.onBlocked(__litkoiToken, 'js_drag_error', String(e));
                    }
                  }
                  setTimeout(tTick, 16 + Math.floor(Math.random() * 20));
                } catch (e) {
                  LitkoiCasBridge.onBlocked(__litkoiToken, 'touch_unsupported', String(e));
                }
              }

              if (window.__litkoiDragMode === 'touch') {
                runTouchDrag();
                return;
              }

              btn.dispatchEvent(new MouseEvent('mousedown', {
                bubbles: true, cancelable: true, view: window, clientX: startX, clientY: startY
              }));

              var stepIdx = 0;
              var modeChecked = window.__litkoiDragMode === 'mouse';
              function tick() {
                try {
                  var pt = track[stepIdx];
                  window.dispatchEvent(new MouseEvent('mousemove', {
                    bubbles: true, cancelable: true, view: window, clientX: pt.x, clientY: pt.y
                  }));
                  if (!modeChecked && (pt.x - startX) >= 12) {
                    modeChecked = true;
                    var nowRect = btn.getBoundingClientRect();
                    if (Math.abs(nowRect.left - rect.left) < 2) {
                      window.dispatchEvent(new MouseEvent('mouseup', {
                        bubbles: true, cancelable: true, view: window, clientX: startX, clientY: startY
                      }));
                      window.__litkoiDragMode = 'touch';
                      LitkoiCasBridge.onLog(__litkoiToken, 'drag switch to touch');
                      runTouchDrag();
                      return;
                    }
                    window.__litkoiDragMode = 'mouse';
                    LitkoiCasBridge.onLog(__litkoiToken, 'drag mode=mouse steps=' + track.length + ' dur=' + trackPlan.duration);
                  }
                  stepIdx++;
                  if (stepIdx < track.length) {
                    setTimeout(tick, track[stepIdx].dt);
                  } else {
                    setTimeout(function(){
                      try {
                        window.dispatchEvent(new MouseEvent('mouseup', {
                          bubbles: true, cancelable: true, view: window, clientX: startX + moveX, clientY: startY
                        }));
                        setTimeout(function(){ pollAfterDrag(0); }, 240);
                      } catch (e) {
                        LitkoiCasBridge.onBlocked(__litkoiToken, 'js_drag_error', String(e));
                      }
                    }, releaseDelay);
                  }
                } catch (e) {
                  LitkoiCasBridge.onBlocked(__litkoiToken, 'js_drag_error', String(e));
                }
              }
              setTimeout(tick, 16 + Math.floor(Math.random() * 20));
            } catch (e) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'js_drag_error', String(e));
            }
          };

          function waitSubmitAfterTacClosed(waits) {
            try {
              if (window.__litkoiFormSent) return;
              var codeIn = document.querySelector('#codeInput, input[name="dynamicCode"], input[name="code"]');
              var bodyTxt = document.body ? (document.body.innerText || '') : '';
              if (codeIn || bodyTxt.indexOf('动态') >= 0 || bodyTxt.indexOf('验证码验证') >= 0 || document.title.indexOf('验证') >= 0) {
                LitkoiCasBridge.onBlocked(__litkoiToken, 'dynamic_code', '需要企业微信动态验证码');
                return;
              }
              var errNode = document.querySelector('#error');
              var errMsg = errNode ? (errNode.innerText || errNode.textContent || '').trim() : '';
              if (errMsg && (errMsg.indexOf('密码') >= 0 || errMsg.indexOf('用户名') >= 0 || errMsg.indexOf('不存在') >= 0 || errMsg.indexOf('锁定') >= 0 || errMsg.indexOf('冻结') >= 0)) {
                LitkoiCasBridge.onBlocked(__litkoiToken, 'bad_credentials', errMsg);
                return;
              }
              if (document.querySelector('#tianai-captcha')) {
                waitForCaptcha(0);
                return;
              }
              if (waits >= 20) {
                window.__litkoiSliderAttempt++;
                LitkoiCasBridge.onLog(__litkoiToken, 'tac closed without submit attempt=' + window.__litkoiSliderAttempt + ' err=' + (errMsg || 'none'));
                if (window.__litkoiSliderAttempt >= 4) {
                  LitkoiCasBridge.onBlocked(__litkoiToken, 'slider_closed', errMsg || '滑块验证关闭且未触发登录提交');
                  return;
                }
                window.__litkoiNeedNewImg = true;
                window.__litkoiRefreshClicked = false;
                var reLoginBtn = document.querySelector('#login');
                if (reLoginBtn) reLoginBtn.click();
                setTimeout(function(){ waitForCaptcha(0); }, 450);
                return;
              }
              setTimeout(function(){ waitSubmitAfterTacClosed(waits + 1); }, 210);
            } catch (e) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'js_drag_error', String(e));
            }
          }

          function pollAfterDrag(checks) {
            try {
              if (window.__litkoiFormSent) return;
              var tacEl = document.querySelector('#tianai-captcha');
              if (!tacEl) {
                // TAC 已销毁，确认 2.5s 内是否真正触发表单提交；若被 TAC 自行关闭则立即重试或上报
                waitSubmitAfterTacClosed(0);
                return;
              }
              var errTip = document.querySelector('#tianai-captcha-tips.tianai-captcha-tips-error');
              if (errTip || checks >= 15) {
                window.__litkoiSliderAttempt++;
                LitkoiCasBridge.onLog(__litkoiToken, 'slider attempt ' + window.__litkoiSliderAttempt + ' failed' + (errTip ? ' (tip)' : ' (stay)'));
                if (window.__litkoiSliderAttempt >= 4) {
                  LitkoiCasBridge.onBlocked(__litkoiToken, 'slider_failed', '滑块连续 4 次未通过');
                  return;
                }
                window.__litkoiNeedNewImg = true;
                window.__litkoiRefreshClicked = false;
                setTimeout(function(){ waitForCaptcha(0); }, 500);
                return;
              }
              setTimeout(function(){ pollAfterDrag(checks + 1); }, 160);
            } catch (e) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'js_drag_error', String(e));
            }
          }

          waitForFingerprint(0);
          } catch (e) {
            LitkoiCasBridge.onBlocked(__litkoiToken, 'js_error', String(e));
          }
        })();
    """.trimIndent()
}
    fun buildDynamicCodeScript(code: String, token: String): String {
        val codeJson = JSONObject.quote(code)
        val tokenJson = JSONObject.quote(token)
        return """
            (function(){
              try {
                var __litkoiToken = $tokenJson;
                function visible(el) {
                  if (!el) return false;
                  var st = window.getComputedStyle ? getComputedStyle(el) : null;
                  if (st && (st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0')) return false;
                  var r = el.getBoundingClientRect();
                  return r.width > 0 && r.height > 0;
                }
                function setValue(el, v) {
                  if (el.focus) { try { el.focus(); } catch (e) {} }
                  el.value = v;
                  el.dispatchEvent(new Event('input', {bubbles: true}));
                  el.dispatchEvent(new Event('change', {bubbles: true}));
                }
                var input = document.querySelector('#codeInput, input[name="dynamicCode"], input[name="code"]');
                if (!visible(input)) input = null;
                if (!input) {
                  var cands = document.querySelectorAll('input');
                  for (var i = 0; i < cands.length; i++) {
                    var idn = (cands[i].name || cands[i].id || '').toLowerCase();
                    if (idn === 'username' || idn === 'password') continue;
                    var t = (cands[i].type || 'text').toLowerCase();
                    if ((t === 'text' || t === 'tel' || t === 'number') && visible(cands[i])) { input = cands[i]; break; }
                  }
                }
                if (!input) {
                  LitkoiCasBridge.onBlocked(__litkoiToken, 'no_dynamic_input', '当前页面没有动态验证码输入框');
                  return;
                }
                setValue(input, $codeJson);
                var btn = document.querySelector('#login, button[type="submit"], input[type="submit"]');
                if (!visible(btn)) btn = null;
                if (!btn) {
                  var btns = document.querySelectorAll('button, input[type="button"], input[type="submit"], a');
                  for (var j = 0; j < btns.length; j++) {
                    if (!visible(btns[j])) continue;
                    var txt = (btns[j].innerText || btns[j].value || btns[j].textContent || '');
                    if (txt.indexOf('登录') >= 0 || txt.indexOf('提交') >= 0 || txt.indexOf('确定') >= 0 || txt.indexOf('下一步') >= 0) {
                      btn = btns[j];
                      break;
                    }
                  }
                }
                if (!btn) {
                  LitkoiCasBridge.onBlocked(__litkoiToken, 'no_dynamic_submit', '当前页面没有可提交的按钮');
                  return;
                }
                LitkoiCasBridge.onLog(__litkoiToken, 'dynamic code filled, click submit');
                btn.click();
                LitkoiCasBridge.onSubmitted(__litkoiToken);
              } catch (e) {
                LitkoiCasBridge.onBlocked(__litkoiToken, 'js_error', String(e));
              }
            })();
        """.trimIndent()
    }

    fun buildDynamicCodeProbeScript(token: String): String {
        val tokenJson = JSONObject.quote(token)
        return """
        (function(){
          try {
            var __litkoiToken = $tokenJson;
            var errEl = document.querySelector('#error, .error-tip, #msg, .auth_error');
            var errText = errEl ? (errEl.innerText || errEl.textContent || '').trim() : '';
            if (errText) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'cas_error', errText);
              return;
            }
            var codeInput = document.querySelector('#codeInput, input[name="dynamicCode"], input[name="code"]');
            if (codeInput) {
              LitkoiCasBridge.onBlocked(__litkoiToken, 'dynamic_code', '需要企业微信动态验证码');
              return;
            }
            LitkoiCasBridge.onBlocked(__litkoiToken, 'cas_error', '未找到动态验证码输入框');
          } catch (e) {
            LitkoiCasBridge.onBlocked(__litkoiToken, 'js_error', String(e));
          }
        })();
    """.trimIndent()
    }
}
