package com.slowcore.bench

/** Configuração da reprodução de teste (mesmo processo: a Activity escreve, o serviço lê ao criar o player). */
object BenchConfig {
    /** "native" = nosso processador (velocidade primeiro + efeitos); "sonic" = velocidade do Media3; "bypass" = sem processar */
    @Volatile var chain = "native"
    /** "live" = velocidade direto no processador; "params" = via setPlaybackParameters do Media3 */
    @Volatile var rateMode = "live"
    @Volatile var rate = 0.8f
    @Volatile var bufferMs = 500
    @Volatile var offload = false
    @Volatile var ftz = true
    @Volatile var reverb = true
    @Volatile var textures = true
    @Volatile var partition = 512
    @Volatile var irSeconds = 3f
    @Volatile var processor: BenchProcessor? = null
}
