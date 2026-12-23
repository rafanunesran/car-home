package com.rafa.carhome;

/**
 * 10.6: acerto fino do hodometro. O Tiida 2012 nao informa o km do painel pelo OBD2 (PID 01A6 so e
 * obrigatorio em carros a partir de 2019), entao a central soma a distancia. Essa soma foge um pouco do
 * painel (velocidade em km/h inteiros, pneus). Entre dois km do painel digitados pelo usuario, compara
 * quanto o painel andou com quanto a central somou e aprende o fator. Sem Android, para testar fora.
 */
final class OdoCal {
    /** Distancia minima entre dois acertos para aprender (o painel so mostra km inteiro). */
    static final double MIN_KM = 200;
    private static final double MAX_OFF = 0.05;

    double k = 1;           // km do painel por km somado
    double anchor = -1;     // km do painel no ultimo acerto que serviu de base (-1 = nenhum)
    double fix;             // acertos feitos desde a base (nao foram km rodados)

    /** O usuario digitou o km do painel (inteiro). Devolve o novo km da central. */
    double typed(double odo, double panel) {
        double real = panel + 0.5; // o painel corta a fracao: o meio do km e o menor erro
        if (Double.isNaN(odo) || anchor < 0 || real < anchor) { base(real); return real; }
        double panelRun = real - anchor, ownRun = odo - anchor - fix;
        if (panelRun < MIN_KM) { fix += real - odo; return real; }
        double r = ownRun > 0 ? panelRun / ownRun : 0;
        double nk = k * r;
        // fora disso nao e desvio de sensor: a central ficou desligada em algum trecho ou o km foi digitado errado
        if (Math.abs(r - 1) <= MAX_OFF && Math.abs(nk - 1) <= MAX_OFF) k = nk;
        base(real);
        return real;
    }

    private void base(double real) { anchor = real; fix = 0; }
}
