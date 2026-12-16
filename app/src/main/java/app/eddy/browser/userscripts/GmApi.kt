package app.eddy.browser.userscripts

/**
 * The `GM_*` surface handed to every installed user script.
 *
 * Storage, styles and logging are plain JavaScript over `localStorage`, namespaced per script so two
 * scripts on the same origin cannot read each other's keys. `GM_xmlhttpRequest` is delegated to
 * [UserScriptBridge] because only native code can cross origins.
 */
object GmApi {

    /**
     * Emitted directly before the script body.
     *
     * @param script supplies the id that namespaces storage and the name/description for GM_info.
     * @param bridgeName the injected interface name, or null when the WebView could not register it.
     * @param token proves the caller came from this preamble rather than from the page; the response
     *   callback name is derived from it exactly as [UserScriptBridge.callbackName] does.
     */
    fun preamble(script: InstalledScript, bridgeName: String?, token: String?): String {
        val id = jsString(script.id)
        val scriptName = jsString(script.name)
        val scriptDesc = jsString(script.description)
        val bridge = if (bridgeName != null && token != null) jsString(bridgeName) else "null"
        val auth = jsString(token ?: "")
        val cb = jsString(callbackNameFor(token))
        return """
(function(){
  'use strict';
  var SCRIPT=$id, AUTH=$auth, BRIDGE=$bridge, CBNAME=$cb;
  // Results come back through evaluateJavascript, which only reaches the main frame. A script running in a
  // sub-frame would send its request and then wait forever, so it fails loudly instead.
  var SUBFRAME=window.top!==window;
  if(SUBFRAME) BRIDGE=null;
  var PREFIX='eddygm:'+SCRIPT+':';
  var seq=0;
  var api={};
  // One dispatcher per tab: several scripts share the callback name, so each registers into the same hub
  // instead of overwriting the previous one's handler.
  var HUB=window[CBNAME];
  if(typeof HUB!=='function'||!HUB.hub){
    HUB=function(id,res){
      var fn=HUB.hub[id];
      if(!fn) return;
      delete HUB.hub[id];
      try{ fn(res); }catch(e){ console.error('[Eddy GM] callback threw', e); }
    };
    HUB.hub={};
    window[CBNAME]=HUB;
  }

  function read(k,d){
    try{ var v=localStorage.getItem(PREFIX+k); return v===null?d:JSON.parse(v); }catch(e){ return d; }
  }
  function write(k,v){
    try{ localStorage.setItem(PREFIX+k, JSON.stringify(v===undefined?null:v)); return true; }
    catch(e){ console.error('[Eddy GM] quota exceeded', e); return false; }
  }
  function bodyFor(data){
    if(data===undefined||data===null) return '';
    if(typeof data==='string') return data;
    try{ return JSON.stringify(data); }catch(e){ return String(data); }
  }

  api.info={script:{name:$scriptName,description:$scriptDesc,id:SCRIPT}};

  api.getValue=function(k,d){ return read('v:'+k,d); };
  api.setValue=function(k,v){ return write('v:'+k,v); };
  api.deleteValue=function(k){ try{ localStorage.removeItem(PREFIX+'v:'+k); }catch(e){} };
  api.listValues=function(){
    var out=[];
    try{
      for(var i=0;i<localStorage.length;i++){
        var full=localStorage.key(i);
        if(full&&full.indexOf(PREFIX+'v:')===0) out.push(full.slice((PREFIX+'v:').length));
      }
    }catch(e){}
    return out;
  };
  api.addStyle=function(css){
    var s=document.createElement('style');
    s.textContent=String(css);
    (document.head||document.documentElement).appendChild(s);
    return s;
  };
  api.log=function(){ try{ console.log.apply(console,['[Eddy GM:'+SCRIPT+']'].concat([].slice.call(arguments))); }catch(e){} };

  api.xmlhttpRequest=function(details){
    details=details||{};
    function fire(name,arg){ if(typeof details[name]==='function') try{ details[name](arg); }catch(e){ console.error('[Eddy GM] handler threw', e); } }
    if(!BRIDGE){
      var why=SUBFRAME?'GM_xmlhttpRequest works only in the top frame':'GM_xmlhttpRequest is unavailable in this tab';
      fire('onerror',{status:0,statusText:why,responseText:'',error:why,finalUrl:details.url||''});
      return {abort:function(){}};
    }
    var id=SCRIPT+'#'+(++seq);
    var settled=false;
    HUB.hub[id]=function(res){
      if(settled) return; settled=true;
      if(res.error){
        fire('onerror',{status:0,statusText:res.error,responseText:'',error:res.error,finalUrl:details.url||''});
        fire('onloadend',{status:0,responseText:''});
        return;
      }
      var out={status:res.status,statusText:res.statusText,responseText:res.responseText,
               responseHeaders:res.responseHeaders,finalUrl:res.finalUrl,readyState:4,
               response:res.responseText};
      fire('onreadystatechange',out);
      fire('onload',out);
      fire('onloadend',out);
    };
    try{
      window[BRIDGE].request(AUTH,id,JSON.stringify({
        method:details.method||'GET',
        url:details.url,
        headers:details.headers||{},
        data:bodyFor(details.data),
        timeout:details.timeout||0
      }));
    }catch(e){
      delete HUB.hub[id];
      fire('onerror',{status:0,statusText:String(e),responseText:'',error:String(e),finalUrl:details.url||''});
    }
    return {abort:function(){ delete HUB.hub[id]; settled=true; }};
  };

  // Script-private bindings: the caller destructures this object into its own IIFE scope, so two scripts
  // on the same page never share GM_* state and neither of them lands on `window`.
  return {
    api:api,
    info:api.info,
    getValue:api.getValue, setValue:api.setValue, deleteValue:api.deleteValue,
    listValues:api.listValues, addStyle:api.addStyle, log:api.log,
    xmlhttpRequest:api.xmlhttpRequest
  };
})()
"""
    }

    /**
     * The callback name is the one [UserScriptBridge] publishes, derived the same way so native and page
     * agree without passing another parameter through the injection path. Without a token there is no
     * bridge, so the name only has to be stable, not secret.
     */
    private fun callbackNameFor(token: String?): String =
        UserScriptBridge.NAME + "Cb" + UserScriptBridge.digestOf(token ?: "no-bridge")
}
