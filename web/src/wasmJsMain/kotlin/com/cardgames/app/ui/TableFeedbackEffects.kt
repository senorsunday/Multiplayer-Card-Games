package com.cardgames.app.ui

/**
 * Browser counterpart of the Android player: plays the shared procedural PCM through WebAudio.
 */
object TableFeedbackEffects {
    fun playCue(cue: TableAudioCue, enabled: Boolean) {
        if (!enabled) return
        val pcm = TableAudioSynthesizer.pcmFor(cue)
        val buffer = createBuffer(pcm.size, TableAudioSynthesizer.SAMPLE_RATE) ?: return
        for (i in pcm.indices) setSample(buffer, i, pcm[i] / 32768.0)
        playBuffer(buffer)
    }
}

@JsFun(
    """(length, rate) => {
        try {
            if (!globalThis.__mcgAudio) globalThis.__mcgAudio = new (window.AudioContext || window.webkitAudioContext)();
            return globalThis.__mcgAudio.createBuffer(1, Math.max(1, length), rate);
        } catch (e) { return null; }
    }"""
)
private external fun createBuffer(length: Int, rate: Int): JsAny?

@JsFun("(buf, i, v) => { buf.getChannelData(0)[i] = v; }")
private external fun setSample(buffer: JsAny, index: Int, value: Double)

@JsFun(
    """(buf) => {
        try {
            const ctx = globalThis.__mcgAudio;
            if (ctx.state === 'suspended') ctx.resume();
            const src = ctx.createBufferSource();
            src.buffer = buf; src.connect(ctx.destination); src.start();
        } catch (e) {}
    }"""
)
private external fun playBuffer(buffer: JsAny)
