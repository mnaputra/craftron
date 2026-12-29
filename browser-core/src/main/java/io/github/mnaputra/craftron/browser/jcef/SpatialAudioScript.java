package io.github.mnaputra.craftron.browser.jcef;

import java.util.Locale;

/**
 * Builds the idempotent JavaScript snippet applying spatial gain &amp; stereo pan to every
 * {@code <video>}/{@code <audio>} element of a frame.
 * <p>
 * Each element is routed once through {@code MediaElementAudioSourceNode -> GainNode -> StereoPannerNode}.
 * Capturing a cross-origin stream served without CORS makes Chromium output permanent silence, so those
 * elements are never captured and fall back to scaling {@code el.volume} (distance only, no pan).
 * <p>
 * {@code el.currentSrc} does not tell them apart, because it hides redirects to another origin. Chromium itself does:
 * {@code captureStream()} throws a {@code SecurityError} for exactly those elements once they have data, and
 * otherwise leaves playback alone. It is asked once per element and address.
 * <p>
 * An element can be captured only once, so a page capturing one of these elements for its own Web Audio graph
 * would get an {@code InvalidStateError}; it is handed the already spatialized signal instead.
 */
final class SpatialAudioScript {
    private static final String TEMPLATE = """
            (function(gain,pan){try{
            var s=window.__craftronAudio;
            if(!s){
              s={gain:gain,pan:pan,ctx:null,els:new WeakMap(),recorded:new WeakSet()};
              var capture=AudioContext.prototype.createMediaElementSource;
              AudioContext.prototype.createMediaElementSource=function(el){
                var st=s.els.get(el);
                if(!st||!st.gain||st.handedOver||this===s.ctx)return capture.call(this,el);
                var out=s.ctx.createMediaStreamDestination();
                var node=this.createMediaStreamSource(out.stream);
                st.out.disconnect();st.out.connect(out);st.handedOver=true;
                return node;
              };
              var captureStream=HTMLMediaElement.prototype.captureStream;
              HTMLMediaElement.prototype.captureStream=function(){
                var stream=captureStream.call(this);
                s.recorded.add(this);
                return stream;
              };
              Object.defineProperty(window,'__craftronAudio',{value:s});
              s.readable=function(el){
                try{
                  var stream=captureStream.call(el);
                  var stop=function(){stream.getTracks().forEach(function(track){track.stop();});};
                  /* Chromium adds live tracks to the stream again whenever the element loads something else */
                  stream.onaddtrack=stop;
                  stop();
                  return true;
                }catch(e){return false;}
              };
              s.capturable=function(el,st){
                if(el.paused||el.readyState<2||el.srcObject)return false;
                var src=el.currentSrc||'';
                if(/^(blob|data):/i.test(src))return true;
                /* Stopping our stream would also silence one the page has taken from the same element */
                if(st.src!==src&&!s.recorded.has(el)){st.src=src;st.readable=s.readable(el);}
                return st.src===src&&st.readable;
              };
              s.context=function(){
                if(!s.ctx){try{s.ctx=new AudioContext({sampleRate:48000});}catch(e){s.ctx=new AudioContext();}s.ctx.onstatechange=function(){s.sweep();};}
                if(s.ctx.state==='suspended')s.ctx.resume().catch(function(){});
                return s.ctx;
              };
              s.apply=function(el){
                var st=s.els.get(el);
                if(!st){st={base:el.volume,set:el.volume,gain:null,pan:null,blocked:false,src:null,readable:false};s.els.set(el,st);}
                if(!st.gain){
                  if(Math.abs(el.volume-st.set)>0.0001)st.base=st.set=el.volume;
                  if(!st.blocked&&s.capturable(el,st)){
                    try{
                      var ctx=s.context();
                      if(ctx.state==='running'){
                        var g=ctx.createGain(),p=ctx.createStereoPanner();
                        g.gain.value=s.gain;p.pan.value=s.pan;
                        var srcNode=capture.call(ctx,el);
                        srcNode.connect(g).connect(p).connect(ctx.destination);
                        st.srcNode=srcNode;st.gain=g.gain;st.pan=p.pan;st.out=p;
                        el.volume=st.base;
                      }
                    }catch(e){st.blocked=true;}
                  }
                }
                if(st.gain){
                  var now=s.context().currentTime;
                  st.gain.setTargetAtTime(s.gain,now,0.08);
                  st.pan.setTargetAtTime(s.pan,now,0.08);
                }else{
                  st.set=st.base*s.gain;
                  if(el.volume!==st.set)el.volume=st.set;
                }
              };
              s.sweep=function(){document.querySelectorAll('video,audio').forEach(function(el){try{s.apply(el);}catch(e){}});};
              ['play','playing'].forEach(function(type){
                document.addEventListener(type,function(ev){
                  if(ev.target instanceof HTMLMediaElement)try{s.apply(ev.target);}catch(e){}
                },true);
              });
            }
            s.gain=gain;s.pan=pan;s.sweep();
            }catch(e){}})(%.3f,%.3f);
            """;

    private SpatialAudioScript() {}

    static String build(float gain, float pan) {
        return String.format(Locale.ROOT, TEMPLATE, gain, pan);
    }
}
