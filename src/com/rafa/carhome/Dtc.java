package com.rafa.carhome;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Leitura e descricao de codigos de erro OBD2 (DTC). Java puro, sem Android. */
final class Dtc {
    private Dtc() {}

    /** Interpreta a resposta do ELM327 ao modo 03/07/0A (com ATS0 e ATH0). */
    static List<String> parse(String raw, String mode, boolean can) {
        String want = String.format(Locale.ROOT, "%02X", Integer.parseInt(mode, 16) + 0x40);
        Set<String> out = new LinkedHashSet<>();
        String[] lines = raw.toUpperCase(Locale.ROOT).split("[\\r\\n]+");
        boolean multi = false;
        for (String l : lines) if (l.trim().matches("[0-9A-F]:.*")) { multi = true; break; }
        List<String> chunks = new ArrayList<>();
        if (multi) {
            StringBuilder b = new StringBuilder();
            for (String l : lines) {
                l = l.replace(" ", "").trim();
                if (l.matches("[0-9A-F]{3}")) continue;          // linha de tamanho total
                if (l.matches("[0-9A-F]:.*")) {
                    if (l.startsWith("0:") && b.length() > 0) { chunks.add(b.toString()); b.setLength(0); }
                    b.append(l.substring(2));
                }
            }
            if (b.length() > 0) chunks.add(b.toString());
        } else {
            for (String l : lines) {
                l = l.replace(" ", "").trim();
                if (!l.isEmpty()) chunks.add(l);
            }
        }
        for (String c : chunks) {
            int i = c.indexOf(want);
            if (i < 0) continue;
            String hex = c.substring(i + 2);
            int count = -1;
            if (can && hex.length() >= 2) {
                try { count = Integer.parseInt(hex.substring(0, 2), 16); } catch (NumberFormatException e) { continue; }
                hex = hex.substring(2);
            }
            int n = hex.length() / 4;
            if (count >= 0) n = Math.min(n, count);
            for (int k = 0; k < n; k++) {
                String h = hex.substring(k * 4, k * 4 + 4);
                if (h.equals("0000")) continue;
                try { out.add(decode(Integer.parseInt(h.substring(0, 2), 16), Integer.parseInt(h.substring(2), 16))); }
                catch (NumberFormatException ignored) {}
            }
        }
        return new ArrayList<>(out);
    }

    static String decode(int a, int b) {
        char letter = "PCBU".charAt((a >> 6) & 3);
        return String.format(Locale.ROOT, "%c%d%X%02X", letter, (a >> 4) & 3, a & 0xF, b);
    }

    // ---------------------------------------------------------------- descricoes

    private static final Map<String, String> KNOWN = new HashMap<>();
    private static void k(String code, String text) { KNOWN.put(code, text); }
    static {
        k("P0010", "Atuador do comando variável (admissão) B1: circuito");
        k("P0011", "Comando variável (admissão) B1: avanço além do esperado");
        k("P0012", "Comando variável (admissão) B1: atraso além do esperado");
        k("P0016", "Correlação virabrequim x comando de válvulas B1");
        k("P0030", "Aquecedor da sonda lambda B1S1: circuito");
        k("P0031", "Aquecedor da sonda lambda B1S1: sinal baixo");
        k("P0032", "Aquecedor da sonda lambda B1S1: sinal alto");
        k("P0037", "Aquecedor da sonda lambda B1S2: sinal baixo");
        k("P0038", "Aquecedor da sonda lambda B1S2: sinal alto");
        k("P0100", "Sensor de fluxo de ar (MAF): circuito");
        k("P0101", "Sensor de fluxo de ar (MAF): faixa/desempenho");
        k("P0102", "Sensor de fluxo de ar (MAF): sinal baixo");
        k("P0103", "Sensor de fluxo de ar (MAF): sinal alto");
        k("P0105", "Sensor de pressão do coletor (MAP): circuito");
        k("P0106", "Sensor MAP: faixa/desempenho");
        k("P0107", "Sensor MAP: sinal baixo");
        k("P0108", "Sensor MAP: sinal alto");
        k("P0110", "Sensor de temperatura do ar: circuito");
        k("P0112", "Sensor de temperatura do ar: sinal baixo");
        k("P0113", "Sensor de temperatura do ar: sinal alto");
        k("P0115", "Sensor de temperatura do motor: circuito");
        k("P0116", "Sensor de temperatura do motor: faixa/desempenho");
        k("P0117", "Sensor de temperatura do motor: sinal baixo");
        k("P0118", "Sensor de temperatura do motor: sinal alto");
        k("P0120", "Sensor de posição da borboleta: circuito");
        k("P0121", "Sensor de posição da borboleta: faixa/desempenho");
        k("P0122", "Sensor de posição da borboleta: sinal baixo");
        k("P0123", "Sensor de posição da borboleta: sinal alto");
        k("P0125", "Temperatura do motor insuficiente para malha fechada");
        k("P0128", "Válvula termostática: motor abaixo da temperatura normal");
        k("P0130", "Sonda lambda B1S1: circuito");
        k("P0131", "Sonda lambda B1S1: tensão baixa");
        k("P0132", "Sonda lambda B1S1: tensão alta");
        k("P0133", "Sonda lambda B1S1: resposta lenta");
        k("P0134", "Sonda lambda B1S1: sem atividade");
        k("P0136", "Sonda lambda B1S2: circuito");
        k("P0137", "Sonda lambda B1S2: tensão baixa");
        k("P0138", "Sonda lambda B1S2: tensão alta");
        k("P0139", "Sonda lambda B1S2: resposta lenta");
        k("P0140", "Sonda lambda B1S2: sem atividade");
        k("P0171", "Mistura pobre (banco 1)");
        k("P0172", "Mistura rica (banco 1)");
        k("P0174", "Mistura pobre (banco 2)");
        k("P0175", "Mistura rica (banco 2)");
        k("P0181", "Sensor de temperatura do combustível: faixa/desempenho");
        k("P0201", "Bico injetor do cilindro 1: circuito");
        k("P0202", "Bico injetor do cilindro 2: circuito");
        k("P0203", "Bico injetor do cilindro 3: circuito");
        k("P0204", "Bico injetor do cilindro 4: circuito");
        k("P0300", "Falha de combustão aleatória / múltiplos cilindros");
        k("P0301", "Falha de combustão no cilindro 1");
        k("P0302", "Falha de combustão no cilindro 2");
        k("P0303", "Falha de combustão no cilindro 3");
        k("P0304", "Falha de combustão no cilindro 4");
        k("P0325", "Sensor de detonação: circuito");
        k("P0327", "Sensor de detonação: sinal baixo");
        k("P0328", "Sensor de detonação: sinal alto");
        k("P0335", "Sensor de rotação (virabrequim): circuito");
        k("P0340", "Sensor de fase (comando de válvulas): circuito");
        k("P0350", "Bobina de ignição: circuito primário/secundário");
        k("P0400", "Recirculação de gases (EGR): fluxo");
        k("P0420", "Eficiência do catalisador abaixo do limite (banco 1)");
        k("P0430", "Eficiência do catalisador abaixo do limite (banco 2)");
        k("P0440", "Sistema evaporativo (cânister): falha");
        k("P0441", "Sistema evaporativo: fluxo de purga incorreto");
        k("P0442", "Sistema evaporativo: vazamento pequeno");
        k("P0443", "Válvula de purga do cânister: circuito");
        k("P0446", "Sistema evaporativo: controle de ventilação");
        k("P0455", "Sistema evaporativo: vazamento grande (tampa do tanque?)");
        k("P0456", "Sistema evaporativo: vazamento muito pequeno");
        k("P0460", "Sensor de nível de combustível: circuito");
        k("P0480", "Eletroventilador 1: circuito de controle");
        k("P0500", "Sensor de velocidade do veículo");
        k("P0505", "Controle de marcha lenta");
        k("P0506", "Marcha lenta abaixo do esperado");
        k("P0507", "Marcha lenta acima do esperado");
        k("P0550", "Sensor de pressão da direção hidráulica: circuito");
        k("P0560", "Tensão do sistema (bateria)");
        k("P0562", "Tensão do sistema baixa");
        k("P0563", "Tensão do sistema alta");
        k("P0600", "Comunicação serial com o módulo");
        k("P0603", "Módulo de controle: memória KAM");
        k("P0605", "Módulo de controle: memória ROM");
        k("P0700", "Sistema de controle da transmissão (ver códigos do câmbio)");
        k("P0705", "Sensor de posição da alavanca (PRNDL): circuito");
        k("P0710", "Sensor de temperatura do fluido do câmbio: circuito");
        k("P0715", "Sensor de rotação de entrada/turbina do câmbio");
        k("P0720", "Sensor de rotação de saída do câmbio");
        k("P0725", "Sinal de rotação do motor para o câmbio");
        k("P0740", "Embreagem do conversor de torque: circuito");
        k("P0744", "Embreagem do conversor de torque: intermitente");
        k("P0750", "Solenoide de troca A: circuito");
        k("P0755", "Solenoide de troca B: circuito");
        k("P0760", "Solenoide de troca C: circuito");
        k("P0765", "Solenoide de troca D: circuito");
        k("P0850", "Interruptor de parque/neutro: circuito");
        k("P2096", "Correção pós-catalisador: muito pobre (B1)");
        k("P2097", "Correção pós-catalisador: muito rica (B1)");
        k("P2100", "Motor da borboleta eletrônica: circuito");
        k("P2101", "Motor da borboleta eletrônica: faixa/desempenho");
        k("P2118", "Motor da borboleta eletrônica: corrente");
        k("P2119", "Corpo de borboleta eletrônico: faixa/desempenho");
        k("P2122", "Sensor do pedal D: sinal baixo");
        k("P2123", "Sensor do pedal D: sinal alto");
        k("P2127", "Sensor do pedal E: sinal baixo");
        k("P2128", "Sensor do pedal E: sinal alto");
        k("P2135", "Correlação entre sensores da borboleta A/B");
        k("P2138", "Correlação entre sensores do pedal D/E");
        k("P2A00", "Sonda lambda B1S1: faixa/desempenho");
        k("U0100", "Sem comunicação com a ECU do motor");
        k("U0101", "Sem comunicação com o módulo do câmbio");
        k("U0121", "Sem comunicação com o módulo do ABS");
        k("U0140", "Sem comunicação com o módulo da carroceria (BCM)");
        k("U0155", "Sem comunicação com o painel de instrumentos");
        k("U1000", "Rede CAN: falha de comunicação (Nissan)");
        k("U1001", "Rede CAN: falha de comunicação (Nissan)");
    }

    static String describe(String code) {
        String d = KNOWN.get(code);
        if (d != null) return d;
        char l = code.charAt(0);
        char d1 = code.charAt(1);
        if (l == 'C') return "Chassi (freios, ABS, suspensão)";
        if (l == 'B') return "Carroceria (airbag, ar-condicionado, travas, luzes)";
        if (l == 'U') return "Rede de comunicação entre módulos";
        if (d1 == '1' || d1 == '3') return "Código específico da Nissan (consulte o manual de serviço)";
        switch (code.charAt(2)) {
            case '0': return "Controle de ar/combustível e emissões auxiliares";
            case '1': case '2': return "Medição de ar e combustível (sensores e bicos)";
            case '3': return "Sistema de ignição ou falha de combustão";
            case '4': return "Controle de emissões (catalisador, EGR, cânister)";
            case '5': return "Velocidade, marcha lenta ou entradas auxiliares";
            case '6': return "Módulo de controle ou saídas";
            case '7': case '8': case '9': return "Transmissão (câmbio)";
            case 'A': case 'B': case 'C': return "Sistema híbrido";
            default: return "Código genérico OBD2";
        }
    }
}
