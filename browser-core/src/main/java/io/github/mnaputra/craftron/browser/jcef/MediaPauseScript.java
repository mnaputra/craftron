package io.github.mnaputra.craftron.browser.jcef;

/**
 * Builds the idempotent JavaScript snippet pausing every playing {@code <video>}/{@code <audio>} element of a
 * frame while the game is paused, and resuming exactly those elements afterwards. Media the player or the page
 * had already paused stays paused.
 */
final class MediaPauseScript {
    private static final String TEMPLATE = """
            (function(paused){try{
            var s=window.__craftronPause;
            if(!s){
              if(!paused)return;
              s={on:false,held:new Set(),quota:0};
              Object.defineProperty(window,'__craftronPause',{value:s});
              s.hold=function(el){if(!el.paused&&!el.ended){s.held.add(el);el.pause();}};
              ['play','playing'].forEach(function(type){
                document.addEventListener(type,function(ev){
                  /* The quota keeps a page that restarts its media on every pause from spinning */
                  if(s.on&&ev.target instanceof HTMLMediaElement&&s.quota-->0)s.hold(ev.target);
                },true);
              });
            }
            s.on=paused;
            if(paused){
              s.quota=10;
              document.querySelectorAll('video,audio').forEach(s.hold);
            }else{
              s.held.forEach(function(el){if(el.isConnected&&el.paused)el.play().catch(function(){});});
              s.held.clear();
            }
            }catch(e){}})(%b);
            """;

    private MediaPauseScript() {}

    static String build(boolean paused) {
        return String.format(TEMPLATE, paused);
    }
}
