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
          var acc=document.querySelector('#username');
          var pwd=document.querySelector('#password');
          if(acc&&pwd&&$hasCreds){
            if(!acc.value){
              acc.value=$account;
              acc.dispatchEvent(new Event('input',{bubbles:true}));
            }
            if(!pwd.value){
              pwd.value=$password;
              pwd.dispatchEvent(new Event('input',{bubbles:true}));
            }
          }
          var f=document.querySelector('#form')||document.querySelector('form');
          if(f&&!f.__luolitSsoBound){
            f.__luolitSsoBound=true;
            var save=function(){
              var u=document.querySelector('#username'), p=document.querySelector('#password');
              if(u&&p&&u.value&&p.value) $saveCall;
            };
            f.addEventListener('submit', save, true);
            f.addEventListener('click', function(ev){
              var t=ev.target&&ev.target.closest?ev.target.closest('button,input[type=submit],.btn'):null;
              if(t) save();
            }, true);
          }
        })();
    """.trimIndent()
}
