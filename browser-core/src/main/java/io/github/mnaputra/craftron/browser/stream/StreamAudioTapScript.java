package io.github.mnaputra.craftron.browser.stream;

/**
 * Idempotent JavaScript audio tap injected into Mode B host pages (all frames) to capture audio from:
 * <ul>
 *     <li>HTML {@code <video>}/{@code <audio>} elements captured by {@code SpatialAudioScript}</li>
 *     <li>Direct WebAudio graphs synthesized by browser games/apps connecting to {@code AudioContext.destination}</li>
 * </ul>
 * Encodes stereo 48 kHz Opus via WebCodecs {@code AudioEncoder} and reports packets through {@code craftronQuery}
 * (bypassing page CSP socket restrictions). Detects cross-origin non-CORS media via {@code captureStream()} without
 * silencing local playback, and resets audio clock alignment smoothly on seek/new media so YouTube never drops audio.
 */
public final class StreamAudioTapScript {
    public static final String PREFIX = "stream-audio:";

    public static final String INSTALL = """
            (function(){
              if(window.__craftronStreamTap||!window.craftronQuery)return;
              const tap={nodes:new WeakMap(),tapped:new WeakSet(),outputs:new Map(),refused:new WeakMap(),state:''};
              Object.defineProperty(window,'__craftronStreamTap',{value:tap});
              const send=obj=>window.craftronQuery({request:'stream-audio:'+JSON.stringify(obj),onSuccess(){},onFailure(){}});

              function ensureOutput(ctx){
                let out=tap.outputs.get(ctx);
                if(!out){
                  out=ctx.createMediaStreamDestination();
                  tap.outputs.set(ctx,out);
                  const track=out.stream.getAudioTracks()[0];
                  if(track&&window.MediaStreamTrackProcessor&&window.AudioEncoder){
                    pumpTrack(track).catch(e=>send({state:'failed',error:String(e)}));
                  }
                }
                return out;
              }

              async function pumpTrack(track){
                const reader=new MediaStreamTrackProcessor({track}).readable.getReader();
                let enc=null,batch=[],lag=Infinity,lastFlush=performance.now(),sr=48000,ch=2;
                const flush=()=>{
                  if(!batch.length)return;
                  send({packets:batch,now:performance.now(),lag,rate:sr,ch});
                  batch=[];
                  lastFlush=performance.now();
                };
                for(;;){
                  const {value:data,done}=await reader.read();
                  if(done){flush();return;}
                  const sampleLag=performance.now()-(data.timestamp+data.duration)/1000;
                  if(lag===Infinity||Math.abs(sampleLag-lag)>1000)lag=sampleLag;
                  else lag=Math.min(lag,sampleLag);
                  if(!enc){
                    sr=data.sampleRate||48000;
                    ch=Math.min(2,Math.max(1,data.numberOfChannels||2));
                    enc=new AudioEncoder({
                      error:e=>send({state:'failed',error:String(e)}),
                      output(chunk){
                        const bytes=new Uint8Array(chunk.byteLength);
                        chunk.copyTo(bytes);
                        let bin='';
                        for(let i=0;i<bytes.length;i++)bin+=String.fromCharCode(bytes[i]);
                        batch.push({t:chunk.timestamp,d:btoa(bin)});
                        if(batch.length>=5||performance.now()-lastFlush>=120){
                          flush();
                        }
                      }
                    });
                    enc.configure({codec:'opus',sampleRate:sr,numberOfChannels:ch,bitrate:96000});
                  }
                  if(enc.state==='configured'&&enc.encodeQueueSize<16)enc.encode(data);
                  data.close();
                }
              }

              const origCapture=AudioContext.prototype.createMediaElementSource;
              AudioContext.prototype.createMediaElementSource=function(el){
                const node=origCapture.call(this,el);
                tap.nodes.set(el,node);
                try{node.connect(ensureOutput(this));tap.tapped.add(el);}catch(_){}
                return node;
              };

              // Also tap direct WebAudio graphs (e.g. browser games) connecting straight to destination,
              // skipping SpatialAudioScript's own AudioContext (we tap its pre-spatial st.srcNode instead).
              const origConnect=AudioNode.prototype.connect;
              AudioNode.prototype.connect=function(dest){
                const res=origConnect.apply(this,arguments);
                try{
                  const sp=window.__craftronAudio;
                  if(dest&&this.context&&dest===this.context.destination&&(!sp||this.context!==sp.ctx)&&!tap.tapped.has(this)){
                    tap.tapped.add(this);
                    origConnect.call(this,ensureOutput(this.context));
                  }
                }catch(_){}
                return res;
              };

              function isCorsBlocked(el){
                const src=el.currentSrc||'';
                if(/^(blob|data):/i.test(src))return false;
                let info=tap.refused.get(el);
                if(!info||info.src!==src){
                  info={src,blocked:false};
                  try{
                    const st=el.captureStream();
                    const stop=()=>st.getTracks().forEach(t=>t.stop());
                    st.onaddtrack=stop;
                    stop();
                  }catch(e){info.blocked=(e&&e.name==='SecurityError');}
                  tap.refused.set(el,info);
                }
                return info.blocked;
              }

              setInterval(()=>{
                let blocked=false,captured=false;
                const sp=window.__craftronAudio;
                document.querySelectorAll('video,audio').forEach(el=>{
                  const spState=sp&&sp.els?sp.els.get(el):null;
                  const node=(spState&&spState.srcNode)||tap.nodes.get(el);
                  if(node){
                    captured=true;
                    if(!tap.tapped.has(el)){
                      tap.tapped.add(el);
                      try{origConnect.call(node,ensureOutput(node.context));}catch(_){}
                    }
                  }else if(!el.paused&&el.readyState>=2&&!el.srcObject&&isCorsBlocked(el)){
                    blocked=true;
                  }
                });
                const st=blocked?'blocked':captured?'tapped':'none';
                if(st!==tap.state){
                  const prev=tap.state;
                  tap.state=st;
                  if(st!=='none'||prev!=='')send({state:st});
                }
              },350);
            })();
            """;

    private StreamAudioTapScript() {}
}
