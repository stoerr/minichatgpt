/**
 * AudioWorklet processor for Talk Mode voice-activity detection (Android VAD path).
 *
 * Runs on the audio-rendering thread and is responsible for the DSP that does not need
 * any main-thread state: anti-alias low-pass filtering, decimation to 16 kHz (the rate
 * the WebRTC GMM VAD expects), and conversion to int16 PCM. The processed chunk is posted
 * back to the main thread, which owns the VAD decision logic (which depends on `state`,
 * the Emscripten WASM module, timers, recorder, etc.).
 *
 * This replaces the deprecated ScriptProcessorNode, which processed on the main thread and
 * could buffer/jank during speech. Off-thread DSP also lets us apply an anti-alias low-pass
 * before decimation — the old naive block-average downsample allowed high frequencies to
 * alias into the 8 kHz Nyquist band the VAD inspects.
 */

// 16 kHz target rate — must match TALK_VAD_SAMPLE_RATE in voice-controls.js.
const TALK_VAD_SAMPLE_RATE = 16000;
// Anti-alias cutoff. Just below 8 kHz (16 kHz Nyquist); a 2nd-order Butterworth gives a
// few dB of attenuation at 8 kHz, enough for a 20 ms VAD frame analysis.
const TALK_VAD_LOWPASS_CUTOFF = 7000;

class TalkVadProcessor extends AudioWorkletProcessor {
  constructor() {
    super();
    // Residual samples carried between process() callbacks for contiguous decimation.
    this.residual = new Float32Array(0);
  }

  /**
   * 2nd-order Butterworth low-pass coefficients for the given cutoff and sample rate.
   * Standard bilinear-transform design (with prewarping).
   */
  static lowPassCoefficients(cutoff, sampleRate) {
    const w0 = (2 * Math.PI * cutoff) / sampleRate;
    const c = 1 / Math.tan(w0 / 2);
    const a0 = 1 + Math.SQRT2 * c + c * c;
    return {
      b0: (1 / a0),
      b1: (2 / a0),
      b2: (1 / a0),
      a1: (2 * (c * c - 1)) / a0,
      a2: (1 - Math.SQRT2 * c + c * c) / a0,
    };
  }

  /**
   * Apply a 2nd-order IIR low-pass in place. State machine is stored on `this` so it is
   * continuous across process() calls.
   */
  lowPass(buffer) {
    let coef = this._lp;
    if (!coef) {
      coef = TalkVadProcessor.lowPassCoefficients(TALK_VAD_LOWPASS_CUTOFF, sampleRate);
      this._lp = coef;
      this._x1 = 0;
      this._x2 = 0;
      this._y1 = 0;
      this._y2 = 0;
    }
    let x1 = this._x1;
    let x2 = this._x2;
    let y1 = this._y1;
    let y2 = this._y2;
    for (let i = 0; i < buffer.length; i += 1) {
      const x = buffer[i];
      const y = coef.b0 * x + coef.b1 * x1 + coef.b2 * x2 - coef.a1 * y1 - coef.a2 * y2;
      x2 = x1;
      x1 = x;
      y2 = y1;
      y1 = y;
      buffer[i] = y;
    }
    this._x1 = x1;
    this._x2 = x2;
    this._y1 = y1;
    this._y2 = y2;
    return buffer;
  }

  /** Decimate (after low-pass) from an arbitrary input rate down to 16 kHz. */
  downsample(buffer, inputRate) {
    if (inputRate === TALK_VAD_SAMPLE_RATE) {
      return buffer;
    }
    const ratio = inputRate / TALK_VAD_SAMPLE_RATE;
    const newLength = Math.max(1, Math.floor((buffer.length + this.residual.length) / ratio));
    const result = new Float32Array(newLength);
    let offset = 0;
    // Blend the previous callback's residual tail so decimation windows stay contiguous.
    const combined = new Float32Array(this.residual.length + buffer.length);
    combined.set(this.residual, 0);
    combined.set(buffer, this.residual.length);
    for (let i = 0; i < newLength; i += 1) {
      const start = offset;
      const end = Math.round((i + 1) * ratio);
      let sum = 0;
      let count = 0;
      offset = end;
      for (let s = start; s < end && s < combined.length; s += 1) {
        sum += combined[s];
        count += 1;
      }
      result[i] = count ? sum / count : 0;
    }
    // Keep the unconsumed tail for the next callback.
    const consumed = Math.round(newLength * ratio);
    const kept = combined.slice(consumed);
    this.residual = new Float32Array(kept.length);
    this.residual.set(kept, 0);
    return result;
  }

  /** Convert a Float32 [-1,1] buffer to int16, clamped. */
  toInt16(buffer) {
    const result = new Int16Array(buffer.length);
    for (let i = 0; i < buffer.length; i += 1) {
      const s = Math.max(-1, Math.min(1, buffer[i]));
      result[i] = s < 0 ? s * 0x8000 : s * 0x7fff;
    }
    return result;
  }

  process(inputs) {
    const input = inputs[0] && inputs[0][0];
    if (!input || input.length === 0) {
      return true;
    }
    const filtered = this.lowPass(new Float32Array(input));
    const downsampled = this.downsample(filtered, sampleRate);
    const pcm = this.toInt16(downsampled);
    // Transfer the ArrayBuffer to avoid a copy on the main thread.
    this.port.postMessage(pcm, [pcm.buffer]);
    return true;
  }
}

registerProcessor("talk-vad", TalkVadProcessor);
