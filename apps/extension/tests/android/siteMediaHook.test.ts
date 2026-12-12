import { describe, expect, it, vi } from 'vitest';
import {
  getSiteMediaHook,
  installSiteMediaHook,
  SITE_MEDIA_EVENT,
} from '../../src/android/siteMediaHook.js';

function createFakeWindow() {
  const makeNode = () => ({ connect: vi.fn(), disconnect: vi.fn() });
  const nativeSource = makeNode();
  const nativeSourceConnect = nativeSource.connect;
  const nativePlay = vi.fn(async () => undefined);
  const contextOptions: unknown[] = [];

  class FakeMediaElement {}
  (FakeMediaElement.prototype as { play?: unknown }).play = nativePlay;

  class FakeAudioContext {
    constructor(options?: unknown) {
      contextOptions.push(options);
    }
    createGain() {
      return makeNode();
    }
    createMediaElementSource(_media: unknown) {
      return nativeSource;
    }
  }

  const win = Object.assign(new EventTarget(), {
    Event,
    HTMLMediaElement: FakeMediaElement,
    AudioContext: FakeAudioContext,
  });
  return {
    win: win as unknown as Window & typeof globalThis,
    newMedia: () =>
      new FakeMediaElement() as unknown as HTMLMediaElement & { play(): unknown },
    nativeSource,
    nativeSourceConnect,
    nativePlay,
    contextOptions,
  };
}

describe('gancho do SoundCloud no APK (Etapa 10.9)', () => {
  it('descobre o player tocado fora da pagina e avisa uma vez so', () => {
    const fake = createFakeWindow();
    expect(getSiteMediaHook(fake.win)).toBeNull();
    const hook = installSiteMediaHook(fake.win);
    expect(installSiteMediaHook(fake.win)).toBe(hook);

    const onMedia = vi.fn();
    fake.win.addEventListener(SITE_MEDIA_EVENT, onMedia);
    const media = fake.newMedia();
    media.play();
    media.play();

    expect(getSiteMediaHook(fake.win)?.getMedia()).toBe(media);
    expect(fake.nativePlay).toHaveBeenCalledTimes(2);
    expect(onMedia).toHaveBeenCalledTimes(1);
  });

  it('abre um encaixe entre a fonte e o site, sem o site perceber', () => {
    const fake = createFakeWindow();
    const hook = installSiteMediaHook(fake.win);
    const context = new fake.win.AudioContext();
    const media = fake.newMedia();
    expect(hook.getSharedSource(media)).toBeNull();

    const source = context.createMediaElementSource(media);
    const shared = hook.getSharedSource(media)!;
    expect(source).toBe(fake.nativeSource);
    expect(fake.nativeSourceConnect).toHaveBeenCalledWith(shared.input);
    expect(shared.input.connect).toHaveBeenCalledWith(shared.output);
    expect(shared.context).toBe(context);

    // o site liga a "fonte" ao volume dele: quem chega la e a nossa saida
    const siteVolume = {} as AudioNode;
    source.connect(siteVolume);
    expect(shared.output.connect).toHaveBeenCalledWith(siteVolume);
    source.disconnect();
    expect(shared.output.disconnect).toHaveBeenCalled();
  });

  it('usa a fila de som maior para o eco nao chiar', () => {
    const fake = createFakeWindow();
    installSiteMediaHook(fake.win);
    new fake.win.AudioContext({ latencyHint: 'interactive', sampleRate: 48000 });
    expect(fake.contextOptions).toEqual([{ latencyHint: 0.1, sampleRate: 48000 }]);
  });
});
