package com.luolit.app.login

import com.luolit.app.core.data.security.SecretStore
import org.json.JSONObject

/**
 * 统一身份 CAS 登录页的「自动填表 + 记住账号」脚本。
 *
 * 教务登录、校园卡绑定、查寝三个页面注入的是同一段逻辑，只有保存回调的
 * JS 接口名不同（`LuolitBridge` / `LuolitCardBridge` / `LuolitCheckinBridge`），
 * 所以把脚本抽在这里，回调用 [saveCall] 传进去。
 *
 * `saveCall` 是完整的 JS 表达式，约定使用 `u` / `p` 两个变量（输入框的当前值）。
 */
internal fun casFillScript(
    creds: SecretStore.Credentials?,
    saveCall: String,
): String {
    val account = JSONObject.quote(creds?.account ?: "")
    val password = JSONObject.quote(creds?.password ?: "")
    val hasCreds = creds != null
    return """
        (function(){
          if(location.protocol!=='https:' || location.hostname!=='ids.lit.edu.cn' || location.port) return;
          var lastSaved='';
          var save=function(){
            var u=document.querySelector('#username'), p=document.querySelector('#password');
            if(!u||!p) return;
            var uv=(u.value||'').trim(), pv=p.value||'';
            if(!uv||!pv) return;
            var key=uv+'\u0000'+pv;
            if(key===lastSaved) return;
            lastSaved=key;
            $saveCall;
          };
          if(!document.__luolitSsoDocBound){
            document.__luolitSsoDocBound=true;
            document.addEventListener('submit', save, true);
            document.addEventListener('change', save, true);
            document.addEventListener('keydown', function(ev){
              if(ev&&ev.key==='Enter') save();
            }, true);
            document.addEventListener('click', function(ev){
              var t=ev.target&&ev.target.closest?ev.target.closest('#login,button,input[type=submit],a,.btn,[id*=login],[class*=login]'):null;
              if(t) save();
            }, true);
          }
          var tries=0;
          function bind(){
            var acc=document.querySelector('#username');
            var pwd=document.querySelector('#password');
            var f=document.querySelector('#form')||document.querySelector('form');
            if(f&&!f.__luolitSsoSubmitHooked){
              f.__luolitSsoSubmitHooked=true;
              if(typeof f.submit==='function'){
                var orig=f.submit.bind(f);
                f.submit=function(){
                  save();
                  return orig();
                };
              }
            }
            if(acc&&pwd){
              if($hasCreds){
                if(!acc.value){
                  acc.value=$account;
                  acc.dispatchEvent(new Event('input',{bubbles:true}));
                }
                if(!pwd.value){
                  pwd.value=$password;
                  pwd.dispatchEvent(new Event('input',{bubbles:true}));
                }
              }
              if(!acc.__luolitSsoInputBound){
                acc.__luolitSsoInputBound=true;
                acc.addEventListener('input', save, true);
                acc.addEventListener('blur', save, true);
              }
              if(!pwd.__luolitSsoInputBound){
                pwd.__luolitSsoInputBound=true;
                pwd.addEventListener('input', save, true);
                pwd.addEventListener('blur', save, true);
              }
              save();
              return;
            }
            if(++tries<=25) setTimeout(bind, 200);
          }
          bind();
        })();
    """.trimIndent()
}
