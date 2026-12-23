package com.rafa.carhome;

/**
 * Descobre a marcha engatada (10.3) juntando varias pistas, em vez de so comparar um numero com a tabela.
 *
 * A cada leitura calcula a chance de cada marcha (e do neutro/embreagem) e soma com o que ja sabia:
 *  - km/h por 1000 rpm perto do valor da marcha; a folga cresce em baixa velocidade (o carro so informa
 *    km/h inteiros) e com o giro mudando rapido (velocidade e rotacao nao sao lidas no mesmo instante);
 *  - com a marcha engatada, velocidade e giro sobem juntos. Se um muda sem o outro, a embreagem esta
 *    patinando: e o que fazia uma saida em 2a passar pelo valor da 1a;
 *  - giro de marcha lenta com o carro embalado = ponto morto;
 *  - a marcha nao muda sozinha: precisa de mais de uma leitura contra a atual.
 *
 * Sem nada do Android, para poder ser testado fora da central.
 */
final class GearTracker {
    private static final double SQRT_2PI = Math.sqrt(2 * Math.PI);
    /** Mostra a ultima marcha certa por este tempo com a embreagem pisada (troca de marcha). */
    static final long HOLD_MS = 1500;

    private double[] p;            // chance: 0 = neutro/embreagem, 1.. = marcha
    private double lastLnRpm, lastLnV, lastLnK;
    private long lastAt, sureAt;
    private int sure;              // ultima marcha certa (0 = nenhuma)
    private boolean steady;

    void reset() { p = null; lastAt = 0; sure = 0; steady = false; }

    /** Parado: a proxima saida comeca do zero. */
    void stopped() { reset(); }

    /** Nova leitura com o carro andando. k = km/h por 1000 rpm de cada marcha; tol = folga (0,03 no manual). */
    void step(long now, double speed, double rpm, double[] k, double tol) {
        int n = k.length;
        double lnR = Math.log(rpm / 1000.0), lnV = Math.log(speed), lnK = lnV - lnR;
        boolean first = p == null || p.length != n + 1 || now - lastAt > 4000 || now < lastAt;
        if (first) {
            p = new double[n + 1];
            java.util.Arrays.fill(p, 1.0 / (n + 1));
        }
        double dR = first ? 0 : lnR - lastLnRpm, dV = first ? 0 : lnV - lastLnV, dK = first ? 0 : lnK - lastLnK;
        double quant = 0.4 / speed;
        double s = Math.sqrt(tol * tol + quant * quant + 0.09 * (dR * dR + dV * dV));
        double sd = Math.sqrt(0.7 * tol * tol + 2 * quant * quant + 0.09 * (dR * dR + dV * dV));
        double slip = first ? 1 : Math.exp(-0.5 * dK * dK / (sd * sd));
        steady = !first && Math.abs(dK) < 0.03;

        double sum = 0;
        double[] q = new double[n + 1];
        for (int i = 0; i <= n; i++) {
            // pode trocar de marcha entre duas leituras, mas quase sempre continua na mesma
            double prior = p[i] * 0.94 + (1 - p[i]) * 0.06 / n;
            double like;
            if (i == 0) {
                like = 0.27;
                if (rpm < 950 && n > 1 && lnK > Math.log(k[1] * 1.2)) like *= 8;
            } else {
                double d = (lnK - Math.log(k[i - 1])) / s;
                like = Math.exp(-0.5 * d * d) / (s * SQRT_2PI) * slip;
            }
            q[i] = prior * like;
            sum += q[i];
        }
        for (int i = 0; i <= n; i++) p[i] = sum > 0 ? q[i] / sum : 1.0 / (n + 1);
        lastLnRpm = lnR;
        lastLnV = lnV;
        lastLnK = lnK;
        lastAt = now;
        int b = best();
        if (b > 0 && p[b] >= 0.85) { sure = b; sureAt = now; }
    }

    private int best() {
        int b = 0;
        for (int i = 1; i < p.length; i++) if (p[i] > p[b]) b = i;
        return b;
    }

    /** Marcha para mostrar: a certa, ou a ultima certa durante a troca; 0 = neutro/embreagem. */
    int gear(long now) { return sure > 0 && now - sureAt <= HOLD_MS ? sure : 0; }

    /** Marcha certa nesta leitura (sem segurar a anterior), ou 0. */
    int confirmed() { return sure > 0 && sureAt == lastAt ? sure : 0; }

    /** Boa para aprender: marcha certa, com giro e velocidade andando juntos. */
    boolean solid() { return steady && confirmed() > 0 && p[sure] >= 0.95; }
}
