package io.github.mnaputra.craftron.browser.jcef;

import java.util.Locale;

/**
 * JavaScript reporting the main media and scroll position of a page to Java, and applying shared playback state.
 * <p>
 * Each document watches its own media; {@link PageReport} is the message format. While YouTube shows an ad it
 * plays in the same {@code <video>} element as the content, so its position is flagged instead of reported as
 * content, and nothing is applied to it.
 */
final class PageSyncScript {
    /** Name of the function Chromium offers to pages for sending reports. */
    static final String QUERY_FUNCTION = "craftronQuery";
    static final String QUERY_CANCEL_FUNCTION = "craftronQueryCancel";

    static final String INSTALL = """
            (function(){try{
            if(window.__craftronSync||!window.craftronQuery)return;
            var top=window===window.top,main=null,sent='',sentAt=0,changes=0,quietUntil=0,href=location.href;
            /* The address changes before the new video replaces the old one; wait for it before trusting its time */
            var unsettledUntil=0,scrollTimer=0,doc=Math.floor(Math.random()*1e9);
            var s={};
            Object.defineProperty(window,'__craftronSync',{value:s});
            var now=function(){return performance.now();};
            var area=function(el){var r=el.getBoundingClientRect();return r.width*r.height;};
            s.pick=function(){
              /* Small videos are previews and side players, not what the screen is showing */
              var best=null,bestArea=innerWidth*innerHeight*0.12;
              document.querySelectorAll('video').forEach(function(el){
                if(el.readyState<1)return;
                var a=area(el);
                if(a>=bestArea){best=el;bestArea=a;}
              });
              if(!best)document.querySelectorAll('audio').forEach(function(el){
                if(el.readyState>=1&&(!el.paused||(!best&&el.currentTime>0)))best=el;
              });
              return best;
            };
            s.ad=function(el){return !!el.closest('.ad-showing,.ad-interrupting');};
            s.report=function(){
              if(location.href!==href){href=location.href;unsettledUntil=now()+4000;}
              var el=s.pick(),had=main!==null;
              main=el;
              if(!top&&!el&&!had)return;
              var m=el?[1,Math.round(el.tagName==='VIDEO'?area(el):0),el.paused?0:1,
                now()<unsettledUntil||el.seeking||(!el.paused&&el.readyState<3)?0:1,
                s.ad(el)?1:0,el.currentTime.toFixed(3),
                isFinite(el.duration)?el.duration.toFixed(3):-1,el.playbackRate,changes].join(','):'0';
              var msg=[doc,Math.round(scrollX),Math.round(scrollY),m].join(',');
              if(msg===sent&&now()-sentAt<1500)return;
              sent=msg;sentAt=now();
              craftronQuery({request:msg,onSuccess:function(){},onFailure:function(){}});
            };
            s.apply=function(playing,time,rate){
              var el=s.pick();
              if(!el||s.ad(el))return;
              quietUntil=now()+700;
              if(el.playbackRate!==rate)el.playbackRate=rate;
              if(time>=0){
                var r=el.seekable;
                el.currentTime=r.length?Math.min(time,Math.max(0,r.end(r.length-1)-0.25)):time;
              }
              if(!playing){if(!el.paused)el.pause();}
              else if(el.paused&&(!el.ended||time>=0))el.play().catch(function(){});
            };
            s.scroll=function(x,y){window.scrollTo({left:x,top:y,behavior:'instant'});};
            ['play','pause','seeked','ratechange'].forEach(function(type){
              document.addEventListener(type,function(ev){
                if(ev.target!==main)return;
                if(now()>=quietUntil)changes++;
                s.report();
              },true);
            });
            document.addEventListener('loadedmetadata',function(ev){
              /* Gives the player a moment to say whether this is an ad */
              if(ev.target instanceof HTMLMediaElement&&(!main||ev.target===main))unsettledUntil=now()+700;
            },true);
            if(top)addEventListener('scroll',function(){
              if(!scrollTimer)scrollTimer=setTimeout(function(){scrollTimer=0;s.report();},120);
            },{passive:true});
            setInterval(s.report,500);
            s.report();
            }catch(e){}})();
            """;

    private PageSyncScript() {}

    static String applyMedia(boolean playing, double timeSeconds, double rate) {
        return String.format(Locale.ROOT,
                "window.__craftronSync&&window.__craftronSync.apply(%b,%.3f,%.3f);", playing, timeSeconds, rate);
    }

    static String scrollTo(int x, int y) {
        return "window.__craftronSync&&window.__craftronSync.scroll(" + x + "," + y + ");";
    }
}
