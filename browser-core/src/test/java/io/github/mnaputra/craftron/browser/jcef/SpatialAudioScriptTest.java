package io.github.mnaputra.craftron.browser.jcef;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Scriptable;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpatialAudioScriptTest {
    /**
     * Stand-ins for the parts of Chromium the script uses. {@code foreign} media ended up at another origin without
     * CORS headers, which only {@code captureStream()} reveals.
     */
    private static final String PAGE = """
            var window=this,elements=[],contextState='running';
            var document={querySelectorAll:function(){return elements;},addEventListener:function(){}};
            function track(){return {live:true,stop:function(){this.live=false;}};}
            function HTMLMediaElement(src,foreign){
              this.currentSrc=src;this.foreign=foreign;this.volume=1;this.readyState=4;this.paused=false;
              this.captured=false;this.streams=[];elements.push(this);
            }
            HTMLMediaElement.prototype.captureStream=function(){
              var tracks=[track(),track()],stream={tracks:tracks,getTracks:function(){return tracks;}};
              this.streams.push(stream);
              if(this.foreign&&this.readyState>0)throw new Error('SecurityError');
              return stream;
            };
            function param(){return {value:0,setTargetAtTime:function(value){this.value=value;}};}
            function node(){return {gain:param(),pan:param(),connect:function(next){return next;}};}
            function AudioContext(){this.state=contextState;this.currentTime=0;}
            AudioContext.prototype={createGain:node,createStereoPanner:node,
              resume:function(){return {'catch':function(){}};},
              createMediaElementSource:function(el){el.captured=true;return node();}};
            """;

    private Context context;
    private Scriptable page;

    @BeforeEach
    void openPage() {
        context = Context.enter();
        context.setInterpretedMode(true);
        context.setLanguageVersion(Context.VERSION_ES6);
        page = context.initStandardObjects();
        run(PAGE);
    }

    @AfterEach
    void closePage() {
        Context.exit();
    }

    private Object run(String js) {
        return context.evaluateString(page, js, "test", 1, null);
    }

    private void apply(float gain, float pan) {
        run(SpatialAudioScript.build(gain, pan));
    }

    private void assertPage(String condition) {
        assertEquals(true, run(condition), condition);
    }

    @Test
    void formatsArgumentsWithDotDecimalsRegardlessOfSystemLocale() {
        Locale previous = Locale.getDefault();
        try {
            // Indonesian locale uses ',' as decimal separator, which would corrupt the JS argument list
            Locale.setDefault(Locale.forLanguageTag("id-ID"));
            String js = SpatialAudioScript.build(0.5f, -0.25f);
            assertTrue(js.stripTrailing().endsWith("(0.500,-0.250);"), js);
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void redirectedMediaFadesByVolumeInsteadOfBeingCaptured() {
        run("var el=new HTMLMediaElement('https://site.example/redirects-to-a-cdn',true)");

        apply(0.25f, 1f);

        assertPage("!el.captured&&el.volume===0.25");
    }

    @Test
    void readableMediaIsCapturedWithoutLeavingAStreamRunning() {
        run("var el=new HTMLMediaElement('https://site.example/video',false)");

        apply(0.25f, 1f);

        assertPage("el.captured&&el.volume===1");
        assertPage("el.streams.length===1&&el.streams[0].tracks.every(function(t){return !t.live;})");

        run("el.streams[0].tracks.push(track());el.streams[0].onaddtrack();"); // Chromium does so for new media
        assertPage("el.streams[0].tracks.every(function(t){return !t.live;})");
    }

    @Test
    void eachAddressOfAnElementIsProbedOnce() {
        run("contextState='suspended'"); // Nothing gets captured, so every sweep looks at both elements again
        run("var foreign=new HTMLMediaElement('https://site.example/a',true)");
        run("var readable=new HTMLMediaElement('https://site.example/b',false)");

        apply(1f, 0f);
        apply(0.5f, 0f);
        apply(0.25f, 0f);
        assertPage("foreign.streams.length===1&&readable.streams.length===1");

        run("foreign.currentSrc='https://site.example/c';foreign.foreign=false;__craftronAudio.ctx.state='running'");
        apply(0.25f, 0f);
        assertPage("foreign.streams.length===2&&foreign.captured&&foreign.volume===1");
        assertPage("readable.streams.length===1&&readable.captured");
    }

    @Test
    void mediaIsNotProbedBeforeItHasData() {
        run("var el=new HTMLMediaElement('https://site.example/redirects-to-a-cdn',true);el.readyState=0");

        apply(0.5f, 0f);
        assertPage("el.streams.length===0&&!el.captured&&el.volume===0.5");

        run("el.readyState=4");
        apply(0.5f, 0f);
        assertPage("el.streams.length===1&&!el.captured&&el.volume===0.5");
    }

    @Test
    void mediaSourceStreamsAreCapturedWithoutAProbe() {
        run("var el=new HTMLMediaElement('blob:https://www.youtube.com/1234',false)");

        apply(0.5f, 0f);

        assertPage("el.streams.length===0&&el.captured&&el.volume===1");
    }

    @Test
    void recordingOfAPageIsLeftAlone() {
        run("var el=new HTMLMediaElement('https://site.example/video',false);el.paused=true");
        apply(0.5f, 0f);
        run("var recording=el.captureStream();el.paused=false");

        apply(0.5f, 0f);

        assertPage("el.streams.length===1&&recording.tracks.every(function(t){return t.live;})");
        assertPage("!el.captured&&el.volume===0.5");
    }
}
