// Base de codigos de erro OBD2 (DTC) em portugues, usada pela central (menu ⚙) e pelo celular.
// Cada linha: CODIGO|o que significa|gravidade (1 pode rodar, 2 verificar logo, 3 parar o carro)|causas (;)|o que fazer
// Faixas repetitivas (sondas, bicos, bobinas, cilindros) sao geradas no fim do arquivo.
(function () {
  const RAW = `
P0010|Atuador do comando variável de admissão (banco 1): falha no circuito|2|Solenoide do comando variável (VTC) com defeito;Chicote ou conector do solenoide oxidado/solto;Óleo velho ou nível baixo|Confira o nível e a idade do óleo. Meça a resistência do solenoide VTC e revise o conector.
P0011|Comando variável de admissão (banco 1): avançado demais|2|Óleo do motor baixo, velho ou de viscosidade errada;Solenoide VTC travado ou com filtro entupido;Corrente de comando esticada ou fora do ponto|Muito comum em Nissan: troque o óleo e o filtro com a especificação do manual. Se voltar, limpe/troque o solenoide VTC e verifique a corrente.
P0012|Comando variável de admissão (banco 1): atrasado demais|2|Óleo baixo ou velho;Solenoide VTC travado;Corrente de comando esticada|Troque o óleo e o filtro; se persistir, teste o solenoide VTC e confira o ponto da corrente.
P0013|Atuador do comando variável de escape (banco 1): falha no circuito|2|Solenoide do comando de escape com defeito;Chicote/conector danificado|Teste o solenoide do comando de escape e o chicote.
P0014|Comando variável de escape (banco 1): avançado demais|2|Óleo baixo ou velho;Solenoide travado;Corrente de comando esticada|Troque o óleo; se persistir, teste o solenoide e confira o ponto.
P0016|Sincronismo entre virabrequim e comando de válvulas (banco 1)|3|Corrente/correia dentada pulada ou esticada;Sensor de rotação ou de fase com defeito;Solenoide VTC travado|Evite rodar: ponto errado pode danificar o motor. Leve para conferir o sincronismo da corrente e os sensores CKP/CMP.
P0017|Sincronismo virabrequim x comando de escape (banco 1)|3|Corrente de comando esticada ou pulada;Sensor de fase do escape com defeito|Confira o ponto da corrente e o sensor de fase do escape antes de rodar muito.
P0030|Aquecedor da sonda lambda (antes do catalisador): circuito|1|Resistência de aquecimento da sonda queimada;Fusível ou relé do aquecedor;Chicote danificado|O carro roda, mas consome mais com o motor frio. Teste a resistência do aquecedor e, se aberta, troque a sonda.
P0036|Aquecedor da sonda lambda (depois do catalisador): circuito|1|Resistência de aquecimento queimada;Chicote danificado|Teste a resistência do aquecedor da sonda de trás e troque a sonda se estiver aberta.
P0068|Pressão do coletor x vazão de ar não batem|2|Entrada falsa de ar depois do sensor MAF;Sensor MAF sujo;Corpo de borboleta sujo|Procure vazamentos na mangueira de admissão, limpe o MAF e o corpo de borboleta.
P0087|Pressão de combustível baixa|3|Bomba de combustível fraca;Filtro de combustível entupido;Regulador de pressão com defeito|Pode apagar o motor. Meça a pressão na linha e verifique bomba e filtro.
P0088|Pressão de combustível alta|2|Regulador de pressão travado;Linha de retorno obstruída|Meça a pressão e verifique o regulador.
P0100|Sensor de fluxo de ar (MAF): falha no circuito|2|Sensor MAF com defeito;Conector solto ou oxidado;Fiação danificada|Desligue e religue o conector, limpe o MAF com spray próprio. Se continuar, troque o sensor.
P0101|Sensor de fluxo de ar (MAF): leitura fora do esperado|2|MAF sujo;Filtro de ar muito sujo;Entrada falsa de ar na admissão|Limpe o MAF com spray de limpeza de sensor (nunca toque no fio), troque o filtro de ar e procure mangueiras rachadas.
P0102|Sensor de fluxo de ar (MAF): sinal baixo|2|MAF sujo ou com defeito;Conector solto;Fio de sinal em curto com o terra|Confira conector e fiação; limpe ou troque o MAF.
P0103|Sensor de fluxo de ar (MAF): sinal alto|2|MAF com defeito;Curto com a alimentação no chicote|Confira a fiação e troque o MAF se o sinal continuar alto.
P0105|Sensor de pressão do coletor (MAP): circuito|2|Sensor MAP com defeito;Mangueira de vácuo solta;Conector oxidado|Verifique a mangueira de vácuo e o conector do MAP.
P0106|Sensor de pressão do coletor (MAP): leitura fora do esperado|2|Vazamento de vácuo;Sensor MAP com defeito|Procure vazamentos de vácuo e teste o sensor MAP.
P0107|Sensor de pressão do coletor (MAP): sinal baixo|2|Sensor MAP com defeito;Fiação aberta ou em curto|Confira a alimentação de 5 V e o sinal do sensor.
P0108|Sensor de pressão do coletor (MAP): sinal alto|2|Sensor MAP com defeito;Mangueira de vácuo furada|Verifique a mangueira de vácuo e troque o sensor se preciso.
P0110|Sensor de temperatura do ar de admissão: circuito|1|Sensor (geralmente junto do MAF) com defeito;Conector solto|Revise o conector do sensor de temperatura do ar/MAF.
P0111|Sensor de temperatura do ar de admissão: leitura fora do esperado|1|Sensor com defeito;Leitura incoerente com a temperatura do motor|Compare a leitura com a temperatura ambiente com o motor frio; troque se estiver errada.
P0112|Sensor de temperatura do ar de admissão: sinal baixo|1|Sensor em curto;Fiação em curto com o terra|Confira o chicote e troque o sensor se necessário.
P0113|Sensor de temperatura do ar de admissão: sinal alto|1|Sensor desconectado ou aberto;Conector oxidado|Confira se o conector do sensor/MAF está bem encaixado.
P0115|Sensor de temperatura do motor: circuito|2|Sensor de temperatura com defeito;Conector oxidado|Teste o sensor; sem ele a ventoinha pode ligar sem parar e o consumo sobe.
P0116|Sensor de temperatura do motor: leitura fora do esperado|2|Sensor com defeito;Válvula termostática travada aberta;Nível baixo de líquido de arrefecimento|Confira o nível do líquido de arrefecimento e a válvula termostática.
P0117|Sensor de temperatura do motor: sinal baixo|2|Sensor em curto;Fiação em curto com o terra|Teste o sensor e o chicote.
P0118|Sensor de temperatura do motor: sinal alto|2|Sensor desconectado ou aberto;Conector oxidado|Confira o conector do sensor de temperatura e troque o sensor se estiver aberto.
P0120|Sensor de posição da borboleta (TPS) A: circuito|2|TPS com defeito;Corpo de borboleta sujo;Fiação danificada|Limpe o corpo de borboleta e confira o conector. Depois, faça o reaprendizado da borboleta (Nissan: procedimento de "idle air volume learning").
P0121|Sensor de posição da borboleta A: leitura fora do esperado|2|TPS com defeito;Corpo de borboleta sujo|Limpe o corpo de borboleta e faça o reaprendizado da marcha lenta.
P0122|Sensor de posição da borboleta A: sinal baixo|2|TPS com defeito;Fiação aberta ou em curto|Confira o chicote do corpo de borboleta; troque o corpo se o sensor falhar.
P0123|Sensor de posição da borboleta A: sinal alto|2|TPS com defeito;Curto com a alimentação|Confira o chicote e o corpo de borboleta.
P0125|Motor demora para chegar na temperatura de funcionamento|1|Válvula termostática travada aberta;Sensor de temperatura com defeito;Nível baixo de líquido de arrefecimento|Troque a válvula termostática (causa mais comum) e confira o nível do líquido.
P0128|Temperatura do motor abaixo do esperado (válvula termostática)|1|Válvula termostática travada aberta;Sensor de temperatura com defeito;Ventoinha ligando sem parar|Troque a válvula termostática. O carro roda, mas gasta mais e o aquecedor demora.
P0130|Sonda lambda antes do catalisador (banco 1): circuito|2|Sonda lambda com defeito;Fiação danificada;Vazamento no escapamento antes da sonda|Teste a sonda e procure vazamentos no coletor de escape.
P0133|Sonda lambda antes do catalisador (banco 1): resposta lenta|1|Sonda envelhecida;Contaminação por óleo ou aditivo;Vazamento no escapamento|Sonda envelhecida é o mais comum: troque a sonda dianteira.
P0134|Sonda lambda antes do catalisador (banco 1): sem atividade|2|Sonda morta;Aquecedor da sonda queimado;Fiação aberta|Troque a sonda dianteira e confira o chicote.
P0171|Mistura pobre (banco 1)|2|Entrada falsa de ar (mangueiras, junta do coletor, válvula PCV);Sensor MAF sujo;Pressão de combustível baixa (bomba ou filtro);Bicos injetores sujos;Combustível com água ou adulterado|Muito comum: procure entrada falsa de ar e limpe o MAF primeiro. Depois verifique pressão de combustível e bicos. Se abasteceu há pouco, desconfie do combustível.
P0172|Mistura rica (banco 1)|2|Bico injetor pingando;Regulador de pressão com defeito;Sensor MAF sujo;Filtro de ar entupido;Sonda lambda com defeito|Troque o filtro de ar, limpe o MAF e verifique bicos e pressão de combustível. Mistura rica estraga o catalisador.
P0174|Mistura pobre (banco 2)|2|Entrada falsa de ar;Sensor MAF sujo;Pressão de combustível baixa|Mesmas causas do P0171, no banco 2 (motores V6/V8).
P0175|Mistura rica (banco 2)|2|Bico injetor pingando;Pressão de combustível alta;MAF sujo|Mesmas causas do P0172, no banco 2.
P0180|Sensor de temperatura do combustível: circuito|1|Sensor com defeito;Fiação danificada|Confira o sensor e o chicote.
P0190|Sensor de pressão do combustível: circuito|2|Sensor com defeito;Fiação danificada|Confira o sensor de pressão na flauta e o chicote.
P0200|Circuito dos bicos injetores|3|Relé ou fusível dos bicos;Chicote dos bicos danificado;Módulo de injeção|Confira fusível, relé e chicote dos bicos.
P0217|Motor superaquecido|3|Nível baixo de líquido de arrefecimento;Ventoinha não liga;Válvula termostática travada fechada;Bomba d'água com defeito;Radiador entupido|PARE o carro e desligue o motor. Não abra o reservatório quente. Confira o nível depois de esfriar e a ventoinha.
P0219|Rotação do motor acima do limite|2|Rotação excessiva (redução de marcha errada);Sensor de rotação com defeito|Evite levar o motor ao corte; se ocorreu sem motivo, teste o sensor de rotação.
P0220|Sensor de posição da borboleta B: circuito|2|Corpo de borboleta com defeito;Fiação danificada|Confira o chicote e o corpo de borboleta.
P0222|Sensor de posição da borboleta B: sinal baixo|2|Corpo de borboleta com defeito;Fiação em curto|Confira chicote e corpo de borboleta.
P0223|Sensor de posição da borboleta B: sinal alto|2|Corpo de borboleta com defeito;Curto com alimentação|Confira chicote e corpo de borboleta.
P0230|Relé da bomba de combustível: circuito|3|Relé da bomba com defeito;Fusível queimado;Fiação danificada|O motor pode não pegar. Confira fusível e relé da bomba.
P0300|Falha de combustão em vários cilindros (aleatória)|3|Velas gastas;Bobinas com defeito;Entrada falsa de ar;Combustível ruim;Bicos injetores sujos;Compressão baixa|Se a luz da injeção estiver piscando, reduza a velocidade e evite acelerar: o catalisador pode derreter. Troque as velas, confira bobinas e procure entrada de ar.
P0325|Sensor de detonação 1: circuito|1|Sensor de detonação com defeito;Chicote danificado|O motor perde um pouco de rendimento. Teste o sensor de detonação e o chicote.
P0327|Sensor de detonação 1: sinal baixo|1|Sensor solto ou com defeito;Fiação aberta|Confira o aperto e o chicote do sensor de detonação.
P0328|Sensor de detonação 1: sinal alto|1|Sensor com defeito;Ruído mecânico no motor;Combustível de baixa qualidade|Confira o sensor e abasteça com combustível de qualidade.
P0335|Sensor de rotação do virabrequim (CKP): circuito|3|Sensor de rotação com defeito;Chicote danificado;Roda fônica danificada|O motor pode apagar e não pegar mais. Troque o sensor de rotação se estiver falhando.
P0336|Sensor de rotação do virabrequim: sinal irregular|3|Sensor sujo ou com defeito;Folga na roda fônica;Chicote com mau contato|Limpe/troque o sensor de rotação e confira o chicote.
P0340|Sensor de fase do comando (CMP): circuito|2|Sensor de fase com defeito;Chicote danificado;Corrente de comando pulada|Teste o sensor de fase; o motor pode demorar para pegar.
P0341|Sensor de fase do comando: sinal fora do esperado|2|Sensor com defeito;Corrente esticada ou pulada|Teste o sensor de fase e confira o sincronismo.
P0400|Sistema EGR: falha no fluxo|1|Válvula EGR suja ou travada;Dutos da EGR entupidos|Limpe ou troque a válvula EGR.
P0401|Sistema EGR: fluxo insuficiente|1|Válvula EGR ou dutos com carvão|Limpe a válvula EGR e os dutos.
P0402|Sistema EGR: fluxo excessivo|2|Válvula EGR travada aberta|Limpe ou troque a válvula EGR; pode causar marcha lenta irregular.
P0420|Catalisador com eficiência abaixo do limite (banco 1)|1|Catalisador desgastado;Sonda lambda traseira com defeito;Vazamento no escapamento;Falhas de combustão antigas que danificaram o catalisador|O carro roda, mas polui mais. Confirme se a sonda traseira está boa e se não há vazamento; resolvido isso, troque o catalisador.
P0421|Catalisador (aquecimento) com eficiência baixa (banco 1)|1|Catalisador desgastado;Sonda traseira com defeito|Mesmas causas do P0420.
P0430|Catalisador com eficiência abaixo do limite (banco 2)|1|Catalisador desgastado;Sonda traseira com defeito;Vazamento no escapamento|Mesmas causas do P0420, no banco 2.
P0440|Sistema de vapores de combustível (cânister): falha|1|Tampa do tanque mal fechada;Válvula de purga do cânister com defeito;Mangueiras do cânister rachadas|Confira se a tampa do tanque fecha bem (dá os cliques). Depois verifique válvula de purga e mangueiras.
P0441|Vapores de combustível: fluxo de purga incorreto|1|Válvula de purga do cânister travada;Mangueira entupida ou solta|Teste a válvula de purga e as mangueiras do cânister.
P0442|Vapores de combustível: vazamento pequeno|1|Tampa do tanque com borracha ressecada;Mangueira do cânister com fissura|Troque a tampa do tanque (barato e resolve na maioria das vezes).
P0443|Válvula de purga do cânister: circuito|1|Válvula de purga com defeito;Conector solto|Teste a válvula de purga e o conector.
P0446|Vapores de combustível: válvula de ventilação|1|Válvula de ventilação do cânister travada;Cânister saturado|Verifique a válvula de ventilação e o cânister.
P0455|Vapores de combustível: vazamento grande|1|Tampa do tanque aberta ou faltando;Mangueira do cânister solta|Confira a tampa do tanque e as mangueiras do cânister.
P0456|Vapores de combustível: vazamento muito pequeno|1|Tampa do tanque;Pequena fissura em mangueira|Troque a tampa do tanque e observe se o código volta.
P0460|Sensor de nível de combustível: circuito|1|Boia do tanque com defeito;Fiação danificada|O marcador de combustível pode ficar errado. Confira a boia e o chicote.
P0461|Sensor de nível de combustível: leitura fora do esperado|1|Boia travando;Pista da boia gasta|Revise a boia do tanque.
P0480|Ventoinha 1: circuito de controle|3|Relé da ventoinha;Fusível;Motor da ventoinha queimado|Risco de superaquecer no trânsito. Confira relé, fusível e motor da ventoinha e fique de olho na temperatura.
P0500|Sensor de velocidade do veículo: falha|2|Sensor de velocidade com defeito;Chicote danificado;Problema no ABS (quando a velocidade vem dele)|Velocímetro e câmbio automático podem se comportar mal. Teste o sensor de velocidade.
P0505|Controle da marcha lenta: falha|2|Corpo de borboleta sujo;Entrada falsa de ar;Válvula de marcha lenta com defeito|Limpe o corpo de borboleta e faça o reaprendizado da marcha lenta.
P0506|Marcha lenta abaixo do esperado|1|Corpo de borboleta sujo;Carga elétrica alta|Limpe o corpo de borboleta e faça o reaprendizado da marcha lenta.
P0507|Marcha lenta acima do esperado|1|Entrada falsa de ar;Corpo de borboleta sujo ou desregulado|Procure entrada de ar, limpe a borboleta e faça o reaprendizado da marcha lenta.
P0520|Sensor de pressão do óleo: circuito|3|Sensor/interruptor de pressão do óleo com defeito;Nível de óleo muito baixo|Confira o nível de óleo AGORA. Se estiver certo, troque o interruptor de pressão do óleo.
P0530|Sensor de pressão do ar-condicionado: circuito|1|Sensor de pressão do A/C com defeito;Gás do ar baixo;Fiação danificada|O ar-condicionado pode não ligar. Confira o sensor e a carga de gás.
P0560|Tensão do sistema: falha|2|Bateria fraca;Alternador com defeito;Terminais da bateria oxidados|Teste bateria e alternador e limpe os terminais.
P0562|Tensão do sistema baixa|2|Bateria fraca;Alternador não carrega;Correia do alternador patinando|Meça a tensão com o motor ligado (deve ficar entre 13,8 e 14,6 V). Teste bateria e alternador.
P0563|Tensão do sistema alta|2|Regulador do alternador com defeito|Meça a tensão com o motor ligado; acima de 15 V, troque o regulador/alternador.
P0600|Comunicação serial com o módulo: falha|2|Módulo de injeção com problema;Rede de comunicação|Confira aterramentos e alimentação do módulo.
P0601|Módulo de injeção: erro de memória|3|Módulo de injeção com defeito|Leve a uma oficina com scanner da marca: pode precisar reprogramar ou trocar o módulo.
P0603|Módulo de injeção: memória de longa duração (KAM)|1|Bateria desconectada recentemente;Alimentação constante do módulo interrompida|Se a bateria foi desligada, apague e observe. Se voltar, confira o fusível de alimentação constante do módulo.
P0605|Módulo de injeção: memória ROM|3|Módulo de injeção com defeito|Leve a uma oficina com scanner da marca.
P0700|Câmbio automático com falha (leia os códigos do câmbio)|2|Qualquer defeito registrado no módulo do câmbio|Este código só avisa. Leia o módulo do câmbio com um scanner completo para ver o defeito real.
P0705|Sensor de posição da alavanca do câmbio: circuito|2|Interruptor de posição (inibidor) desregulado ou com defeito|Regule ou troque o interruptor inibidor do câmbio.
P0710|Sensor de temperatura do fluido do câmbio: circuito|2|Sensor com defeito;Chicote danificado|Teste o sensor de temperatura do fluido.
P0715|Sensor de rotação de entrada do câmbio|2|Sensor com defeito;Chicote danificado|Teste o sensor e o chicote; o câmbio pode entrar em modo de emergência.
P0720|Sensor de rotação de saída do câmbio|2|Sensor com defeito;Chicote danificado|Teste o sensor; o velocímetro pode parar.
P0725|Sinal de rotação do motor para o câmbio|2|Sensor de rotação;Chicote|Teste o sinal de rotação que chega no módulo do câmbio.
P0730|Relação de marcha incorreta|3|Fluido do câmbio baixo ou velho;Embreagens internas gastas;Solenoides com defeito|Confira nível e estado do fluido. Evite rodar muito até diagnosticar.
P0740|Embreagem do conversor de torque: circuito|2|Solenoide do conversor;Fluido velho|Teste o solenoide do conversor e o fluido do câmbio.
P0741|Embreagem do conversor de torque: patinando ou travada desligada|2|Fluido velho;Solenoide do conversor;Conversor desgastado|Troque o fluido do câmbio e teste o solenoide.
P0744|Embreagem do conversor de torque: falha intermitente|2|Conector com mau contato;Solenoide|Revise os conectores do câmbio e o solenoide.
P0750|Solenoide de troca A: circuito|2|Solenoide com defeito;Chicote do câmbio|Teste o solenoide de troca e o chicote.
P0755|Solenoide de troca B: circuito|2|Solenoide com defeito;Chicote do câmbio|Teste o solenoide de troca e o chicote.
P0760|Solenoide de troca C: circuito|2|Solenoide com defeito;Chicote do câmbio|Teste o solenoide de troca e o chicote.
P0765|Solenoide de troca D: circuito|2|Solenoide com defeito;Chicote do câmbio|Teste o solenoide de troca e o chicote.
P0850|Interruptor de parque/neutro: circuito|1|Interruptor inibidor desregulado;Fiação|Regule o interruptor de parque/neutro.
P1148|Controle em malha fechada (banco 1) (Nissan)|2|Sonda lambda dianteira com defeito;Mistura muito pobre ou rica|Específico da Nissan. Resolva primeiro os códigos de sonda ou mistura que aparecerem junto.
P1211|Sinal do ABS/TCS para a injeção (Nissan)|1|Falha no módulo do ABS;Comunicação entre módulos|Leia os códigos do ABS.
P1217|Motor superaquecido (Nissan)|3|Líquido de arrefecimento baixo;Ventoinha não liga;Válvula termostática;Bomba d'água|PARE o carro e deixe esfriar. Confira nível, ventoinhas e vazamentos antes de seguir.
P1564|Interruptor do piloto automático no volante (Nissan)|1|Botão do piloto automático com defeito;Cinta do volante (fita do airbag)|Teste os botões do volante.
P1572|Interruptor do freio do piloto automático (Nissan)|1|Interruptor do pedal de freio desregulado|Regule ou troque o interruptor do pedal de freio.
P1574|Sensor de velocidade do piloto automático (Nissan)|1|Diferença entre a velocidade do ABS e do câmbio|Confira os sensores de velocidade e leia o ABS.
P1610|Imobilizador NATS: modo de bloqueio (Nissan)|3|Muitas tentativas de partida com chave não reconhecida|Desligue, espere 5 s e ligue com a chave original. Se não pegar, a chave precisa ser registrada de novo em oficina com scanner Nissan.
P1611|Imobilizador NATS: código não confere (Nissan)|3|Módulo do imobilizador e injeção desemparelhados|Precisa de scanner Nissan para emparelhar de novo.
P1612|Imobilizador NATS: comunicação (Nissan)|3|Chicote entre o imobilizador e a injeção|Confira o chicote do imobilizador.
P1614|Imobilizador NATS: antena da chave (Nissan)|3|Antena em volta do miolo da ignição;Chip da chave danificado|Teste com a chave reserva. Se pegar, a chave principal está com o chip ruim.
P1615|Imobilizador NATS: chave não reconhecida (Nissan)|3|Chip da chave danificado ou chave não registrada|Teste com a chave reserva; registre a chave em oficina com scanner Nissan.
P1705|Sensor da borboleta para o câmbio (Nissan)|2|TPS do corpo de borboleta;Ajuste do pedal|Faça o reaprendizado da borboleta e confira o TPS.
P1715|Sensor de rotação de entrada do câmbio (Nissan)|2|Sensor de rotação da turbina;Chicote|Teste o sensor; o câmbio pode trocar marchas de forma brusca.
P1730|Intertravamento do câmbio automático (Nissan)|2|Fluido baixo;Solenoides;Embreagens internas|Confira o fluido e leia o módulo do câmbio.
P1777|Motor de passo do câmbio CVT (Nissan)|2|Motor de passo da polia;Chicote|Defeito no CVT: leia o módulo do câmbio e confira o fluido.
P1778|Motor de passo do câmbio CVT: funcionamento (Nissan)|2|Motor de passo;Fluido velho|Troque o fluido do CVT com o fluido NS correto e reavalie.
P1800|Solenoide do coletor de admissão variável (Nissan)|1|Solenoide do VIAS;Mangueira de vácuo solta|Confira a mangueira de vácuo e o solenoide do coletor variável.
P1805|Interruptor do pedal de freio (Nissan)|1|Interruptor do pedal de freio desregulado ou com defeito;Lâmpada de freio queimada|Confira se a luz de freio acende e regule/troque o interruptor do pedal.
P2096|Correção depois do catalisador: mistura pobre demais (banco 1)|1|Vazamento no escapamento;Sonda traseira com defeito;Entrada falsa de ar|Procure vazamento no escapamento e confira as sondas.
P2097|Correção depois do catalisador: mistura rica demais (banco 1)|1|Catalisador fraco;Sonda traseira;Bico pingando|Confira sondas e catalisador.
P2100|Motor da borboleta eletrônica: circuito|3|Corpo de borboleta com defeito;Chicote|O carro pode entrar em modo de emergência (sem aceleração). Confira o chicote e o corpo de borboleta.
P2101|Motor da borboleta eletrônica: funcionamento|3|Corpo de borboleta sujo ou travando;Motor da borboleta gasto|Limpe o corpo de borboleta, faça o reaprendizado e troque se continuar.
P2118|Motor da borboleta eletrônica: corrente|3|Motor da borboleta;Chicote|Confira o chicote e o corpo de borboleta.
P2119|Corpo de borboleta eletrônico: funcionamento|3|Borboleta suja ou travando;Mola de retorno|Limpe o corpo de borboleta e faça o reaprendizado.
P2122|Sensor do pedal do acelerador D: sinal baixo|3|Pedal do acelerador com defeito;Chicote|O carro pode ficar sem aceleração. Confira o conector do pedal.
P2123|Sensor do pedal do acelerador D: sinal alto|3|Pedal do acelerador com defeito;Chicote|Confira o conector e troque o pedal se preciso.
P2127|Sensor do pedal do acelerador E: sinal baixo|3|Pedal do acelerador com defeito;Chicote|Confira o conector e troque o pedal se preciso.
P2128|Sensor do pedal do acelerador E: sinal alto|3|Pedal do acelerador com defeito;Chicote|Confira o conector e troque o pedal se preciso.
P2135|Sensores da borboleta A e B não batem|3|Corpo de borboleta com defeito;Conector oxidado|Confira o conector e troque o corpo de borboleta se continuar.
P2138|Sensores do pedal D e E não batem|3|Pedal do acelerador com defeito;Conector|Confira o conector e troque o pedal se continuar.
P2195|Sonda lambda dianteira travada em pobre (banco 1)|2|Entrada falsa de ar;Sonda com defeito;Pressão de combustível baixa|Procure entrada de ar e confira a sonda dianteira.
P2196|Sonda lambda dianteira travada em rico (banco 1)|2|Bico pingando;Sonda contaminada|Confira bicos e sonda dianteira.
P2A00|Sonda lambda dianteira (banco 1): funcionamento|2|Sonda envelhecida;Vazamento no escapamento|Troque a sonda dianteira (sonda de banda larga/AF nos Nissan novos).
C0035|Sensor de velocidade da roda dianteira esquerda|2|Sensor do ABS sujo ou com defeito;Chicote rompido;Anel dentado danificado|O ABS desliga, mas o freio normal funciona. Limpe e teste o sensor da roda.
C0040|Sensor de velocidade da roda dianteira direita|2|Sensor do ABS sujo ou com defeito;Chicote rompido|O ABS desliga, mas o freio normal funciona. Limpe e teste o sensor da roda.
C0045|Sensor de velocidade da roda traseira esquerda|2|Sensor do ABS sujo ou com defeito;Chicote rompido|O ABS desliga, mas o freio normal funciona. Limpe e teste o sensor da roda.
C0050|Sensor de velocidade da roda traseira direita|2|Sensor do ABS sujo ou com defeito;Chicote rompido|O ABS desliga, mas o freio normal funciona. Limpe e teste o sensor da roda.
C0110|Bomba do ABS: circuito|2|Motor da bomba do ABS;Relé ou fusível|O ABS desliga. Confira fusível e relé da bomba do ABS.
C0265|Relé do módulo do ABS|2|Módulo do ABS;Alimentação|Confira fusíveis e aterramento do ABS.
B0001|Airbag do motorista: circuito|3|Conector do airbag solto;Cinta do volante (fita do airbag) rompida|O airbag pode não abrir. Não mexa sozinho: leve a uma oficina.
B0100|Sistema do airbag: falha|3|Conector solto embaixo do banco;Módulo do airbag|O airbag pode não abrir. Leve a uma oficina especializada.
U0001|Rede CAN de alta velocidade: falha|2|Chicote da rede CAN;Módulo com defeito derrubando a rede|Confira conectores e aterramentos; leia todos os módulos.
U0073|Rede de comunicação: barramento desligado|2|Chicote da rede CAN;Módulo em curto|Confira chicote e conectores da rede.
U0100|Sem comunicação com a injeção|3|Alimentação ou aterramento da injeção;Rede CAN|Confira fusíveis e aterramento do módulo de injeção.
U0101|Sem comunicação com o módulo do câmbio|2|Alimentação do módulo do câmbio;Rede CAN|Confira fusíveis e conectores do módulo do câmbio.
U0121|Sem comunicação com o módulo do ABS|2|Alimentação do ABS;Rede CAN|Confira fusíveis e conector do ABS.
U0140|Sem comunicação com o módulo da carroceria (BCM)|2|Alimentação do BCM;Rede CAN|Confira fusíveis e conectores do BCM.
U0155|Sem comunicação com o painel de instrumentos|2|Alimentação do painel;Rede CAN|Confira fusíveis e o conector do painel.
U1000|Rede CAN: falha de comunicação (Nissan)|2|Mau contato em conector da rede CAN;Bateria fraca;Módulo com defeito|Comum na Nissan com bateria fraca. Teste a bateria, confira aterramentos e apague. Se voltar, leia todos os módulos.
U1001|Rede CAN: falha de comunicação (Nissan)|2|Mau contato em conector da rede CAN;Módulo com defeito|Confira conectores, aterramentos e a bateria.
`;

  const DB = {};
  const add = (code, t, sev, causas, fazer) => { DB[code] = { code, t, sev: +sev, causas: causas.split(';').map(s => s.trim()).filter(Boolean), fazer }; };
  for (const l of RAW.split('\n')) { const p = l.split('|'); if (p.length === 5) add(...p); }

  // ---- faixas geradas
  const pad = n => String(n).padStart(2, '0');
  // falha de combustao por cilindro
  for (let c = 1; c <= 12; c++) add('P03' + pad(c), `Falha de combustão no cilindro ${c}`, 3,
    `Vela do cilindro ${c} gasta;Bobina do cilindro ${c} com defeito;Bico injetor do cilindro ${c} entupido;Compressão baixa no cilindro ${c}`,
    `Se a luz da injeção piscar, alivie o acelerador: o catalisador pode derreter. Troque a bobina de lugar com a de outro cilindro: se o erro mudar de cilindro, é a bobina. Senão, confira vela, bico e compressão.`);
  // bicos injetores
  for (let c = 1; c <= 12; c++) add('P02' + pad(c), `Bico injetor do cilindro ${c}: circuito`, 3,
    `Bico injetor ${c} com bobina aberta;Conector do bico ${c} solto ou oxidado;Chicote danificado`,
    `Meça a resistência do bico ${c} (cerca de 12 Ω) e confira o conector. O motor fica falhando neste cilindro.`);
  // bobinas de ignicao
  for (let c = 1; c <= 12; c++) add('P0' + (350 + c), `Bobina de ignição do cilindro ${c}: circuito`, 3,
    `Bobina ${c} com defeito;Conector da bobina ${c};Chicote danificado`,
    `Troque a bobina ${c} de lugar com outra para confirmar; confira o conector. O motor falha neste cilindro.`);
  // sondas lambda (P0130-P0167): banco/sensor/tipo
  const tipos = { 0: 'circuito', 1: 'sinal baixo', 2: 'sinal alto', 3: 'resposta lenta', 4: 'sem atividade', 5: 'aquecedor: circuito' };
  for (let b = 1; b <= 2; b++) for (let s = 1; s <= 3; s++) for (let t = 0; t <= 5; t++) {
    const code = 'P01' + (30 + (b - 1) * 20 + (s - 1) * 6 + t);
    if (DB[code]) continue;
    const lugar = s === 1 ? 'antes do catalisador' : s === 2 ? 'depois do catalisador' : 'sensor 3';
    add(code, t === 5 ? `Aquecedor da sonda lambda ${lugar} (banco ${b}): circuito` : `Sonda lambda ${lugar} (banco ${b}): ${tipos[t]}`, t === 5 || s > 1 ? 1 : 2,
      t === 5 ? 'Resistência de aquecimento da sonda queimada;Fusível do aquecedor;Chicote' : 'Sonda lambda envelhecida ou contaminada;Fiação danificada;Vazamento no escapamento perto da sonda',
      s === 1 ? 'Teste a sonda dianteira e procure vazamento no coletor de escape. Sonda ruim aumenta o consumo.' : 'A sonda de trás só vigia o catalisador: o carro roda normal. Teste e troque a sonda se preciso.');
  }
  // aquecedores (P0030-P0064)
  for (let b = 1; b <= 2; b++) for (let s = 1; s <= 3; s++) {
    const lugar = s === 1 ? 'antes do catalisador' : s === 2 ? 'depois do catalisador' : 'sensor 3';
    const base = 30 + (b - 1) * 20 + (s - 1) * 6;
    ['circuito de controle', 'controle: sinal baixo', 'controle: sinal alto'].forEach((t, i) => {
      const code = 'P00' + (base + i);
      if (!DB[code]) add(code, `Aquecedor da sonda lambda ${lugar} (banco ${b}): ${t}`, 1, 'Resistência de aquecimento queimada;Fusível ou relé do aquecedor;Chicote danificado',
        'O carro roda, mas a sonda demora a funcionar com o motor frio. Teste a resistência do aquecedor e troque a sonda se estiver aberta.');
    });
  }

  // ---- interpretacao de um codigo qualquer pela estrutura (para os que nao estao na base)
  const SIS = { P: 'Motor e câmbio', C: 'Chassi (freios, ABS, direção, suspensão)', B: 'Carroceria (airbag, ar, travas, luzes)', U: 'Comunicação entre módulos (rede)' };
  function area(code) {
    const l = code[0], d1 = code[1], d2 = code[2];
    if (l !== 'P') return SIS[l];
    if (d1 === '1' || d1 === '3') return 'Código próprio da montadora (Nissan e outras)';
    return ({ 0: 'Ar/combustível e emissões auxiliares', 1: 'Medição de ar e combustível', 2: 'Medição de combustível (bicos, bomba)', 3: 'Ignição e falhas de combustão',
      4: 'Controle de emissões (catalisador, EGR, cânister)', 5: 'Velocidade, marcha lenta e entradas', 6: 'Módulo de injeção e saídas', 7: 'Câmbio', 8: 'Câmbio', 9: 'Câmbio',
      A: 'Sistema híbrido', B: 'Sistema híbrido', C: 'Sistema híbrido' })[d2] || 'Código genérico OBD2';
  }
  const norm = s => String(s || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
  const isCode = q => /^[PCBU][0-3][0-9A-F]{3}$/.test(q);

  window.DTC = {
    db: DB,
    count: () => Object.keys(DB).length,
    isCode,
    /** Ficha do codigo: da base ou montada pela estrutura (generic=true). */
    get(code) {
      code = String(code || '').toUpperCase().trim();
      if (!isCode(code)) return null;
      if (DB[code]) return { ...DB[code], area: area(code), maker: code[1] === '1' || code[1] === '3' };
      return { code, generic: true, area: area(code), maker: code[1] === '1' || code[1] === '3', sev: 0, t: area(code), causas: [], fazer: '' };
    },
    /** Busca por codigo (inteiro ou comeco) ou por palavras (sem acento). */
    search(q, max = 40) {
      const raw = String(q || '').trim().toUpperCase().replace(/\s+/g, '');
      if (!raw) return [];
      if (/^[PCBU][0-9A-F]{0,4}$/.test(raw)) return Object.keys(DB).filter(k => k.startsWith(raw)).sort().slice(0, max).map(k => this.get(k));
      const words = norm(q).split(/\s+/).filter(w => w.length > 1);
      const hits = [];
      for (const e of Object.values(DB)) {
        const tt = norm(e.t), cc = norm(e.causas.join(' ') + ' ' + e.fazer);
        let score = 0;
        for (const w of words) { if (tt.includes(w)) score += 3; else if (cc.includes(w)) score += 1; else { score = -1; break; } }
        if (score > 0 && words.length && tt.startsWith(words[0])) score += 4;
        if (score > 0) hits.push([score, e.code]);
      }
      return hits.sort((a, b) => b[0] - a[0] || a[1].localeCompare(b[1])).slice(0, max).map(h => this.get(h[1]));
    },
    google: (code, car) => 'https://www.google.com/search?q=' + encodeURIComponent(`${code} ${car || ''} código de erro causa solução`.replace(/\s+/g, ' ')),
    ia: (code, car, desc) => 'https://www.google.com/search?udm=50&q=' + encodeURIComponent(
      `O carro ${car || ''} está com o código de erro OBD2 ${code}${desc ? ' (' + desc + ')' : ''}. O que significa, quais as causas mais prováveis neste carro, posso continuar rodando e como resolver? Responda em português do Brasil.`.replace(/\s+/g, ' ')),
  };
})();
