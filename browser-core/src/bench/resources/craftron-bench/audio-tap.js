// Runs in the streamed page and all its frames, before SpatialAudioScript, whose captured sound it copies at full volume.
(function () {
  if (window.__craftronTap || !window.craftronQuery) return;
  const tap = {nodes: new WeakMap(), tapped: new WeakSet(), outputs: new Map(), state: ''};
  Object.defineProperty(window, '__craftronTap', {value: tap});
  const send = object => window.craftronQuery({request: 'audio:' + JSON.stringify(object), onSuccess() {}, onFailure() {}});
  // SpatialAudioScript replaces this later, and leaves elements alone whose sound the page itself takes with it
  const captureStream = HTMLMediaElement.prototype.captureStream;
  const capture = AudioContext.prototype.createMediaElementSource;
  AudioContext.prototype.createMediaElementSource = function (element) {
    const node = capture.call(this, element);
    tap.nodes.set(element, node);
    return node;
  };

  function output(context) {
    let out = tap.outputs.get(context);
    if (!out) {
      out = context.createMediaStreamDestination();
      tap.outputs.set(context, out);
      encode(out.stream.getAudioTracks()[0]).catch(e => send({state: 'failed', error: String(e)}));
    }
    return out;
  }

  async function encode(track) {
    const reader = new MediaStreamTrackProcessor({track}).readable.getReader();
    let encoder = null, packets = [], peak = 0, lag = Infinity;
    for (;;) {
      const {value: data, done} = await reader.read();
      if (done) return;
      // The track has a clock of its own. The packet that got here fastest tells how it relates to that of the page
      lag = Math.min(lag, performance.now() - (data.timestamp + data.duration) / 1000);
      if (!encoder) {
        encoder = new AudioEncoder({error: e => send({state: 'failed', error: String(e)}), output(chunk) {
          const bytes = new Uint8Array(chunk.byteLength);
          chunk.copyTo(bytes);
          packets.push({t: chunk.timestamp, d: btoa(String.fromCharCode(...bytes))});
          if (packets.length === 3) { send({packets, now: performance.now(), lag, peak}); packets = []; peak = 0; }
        }});
        encoder.configure({codec: 'opus', sampleRate: data.sampleRate, numberOfChannels: 2, bitrate: 96000});
        send({state: 'captured', rate: data.sampleRate, channels: data.numberOfChannels});
      }
      const samples = new Float32Array(data.numberOfFrames);
      data.copyTo(samples, {planeIndex: 0, format: 'f32-planar'});
      for (const sample of samples) peak = Math.max(peak, Math.abs(sample));
      if (encoder.state === 'configured') encoder.encode(data);
      data.close();
    }
  }

  // captureStream() refuses exactly the media whose sound Web Audio would replace with silence, and changes nothing
  const refused = new WeakMap();
  function isBlocked(element) {
    let known = refused.get(element);
    if (!known || known.source !== element.currentSrc) {
      known = {source: element.currentSrc, blocked: false};
      try {
        const stream = captureStream.call(element), stop = () => stream.getTracks().forEach(track => track.stop());
        stream.onaddtrack = stop; // Comes with every new source of the element
        stop();
      }
      catch (e) { known.blocked = e.name === 'SecurityError'; }
      refused.set(element, known);
    }
    return known.blocked;
  }

  setInterval(() => {
    let blocked = false, silenced = false, captured = false;
    document.querySelectorAll('video,audio').forEach(element => {
      const node = tap.nodes.get(element);
      if (node) {
        captured = true;
        if (!tap.tapped.has(element)) { tap.tapped.add(element); node.connect(output(node.context)); }
      }
      if (!element.paused && element.readyState >= 2 && !element.srcObject && isBlocked(element)) {
        if (node) silenced = true; else blocked = true;
      }
    });
    const state = silenced ? 'silenced' : blocked ? 'blocked' : captured ? 'tapped' : 'none';
    if (state !== tap.state) send({state: tap.state = state});
  }, 250);
})();
