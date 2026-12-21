// Lista de sensores, estilos e disposicoes do Car Home (gerada de ObdDirect/Tank/GaugeSetupActivity).
// Usada pelo celular quando a central ainda nao esta pareada.
export const CATALOG = {
"sensors": [
{
"key": "0D",
"name": "Velocidade",
"short": "Velocidade",
"unit": "km/h"
},
{
"key": "0C",
"name": "Rotação do motor",
"short": "RPM",
"unit": ""
},
{
"key": "05",
"name": "Temperatura do motor (água)",
"short": "Motor",
"unit": "°C"
},
{
"key": "RV",
"name": "Tensão da bateria (adaptador)",
"short": "Bateria",
"unit": "V"
},
{
"key": "42",
"name": "Tensão do módulo (ECU)",
"short": "Módulo",
"unit": "V"
},
{
"key": "04",
"name": "Carga calculada do motor",
"short": "Carga",
"unit": "%"
},
{
"key": "43",
"name": "Carga absoluta",
"short": "Carga abs.",
"unit": "%"
},
{
"key": "11",
"name": "Posição da borboleta",
"short": "Borboleta",
"unit": "%"
},
{
"key": "45",
"name": "Posição relativa da borboleta",
"short": "Borboleta rel.",
"unit": "%"
},
{
"key": "47",
"name": "Posição absoluta da borboleta B",
"short": "Borboleta B",
"unit": "%"
},
{
"key": "48",
"name": "Posição absoluta da borboleta C",
"short": "Borboleta C",
"unit": "%"
},
{
"key": "4C",
"name": "Borboleta comandada",
"short": "Borb. comandada",
"unit": "%"
},
{
"key": "49",
"name": "Posição do acelerador D",
"short": "Acelerador",
"unit": "%"
},
{
"key": "4A",
"name": "Posição do acelerador E",
"short": "Acelerador E",
"unit": "%"
},
{
"key": "4B",
"name": "Posição do acelerador F",
"short": "Acelerador F",
"unit": "%"
},
{
"key": "5A",
"name": "Posição relativa do acelerador",
"short": "Acelerador rel.",
"unit": "%"
},
{
"key": "0F",
"name": "Temperatura do ar de admissão",
"short": "Ar admissão",
"unit": "°C"
},
{
"key": "46",
"name": "Temperatura ambiente",
"short": "Ambiente",
"unit": "°C"
},
{
"key": "5C",
"name": "Temperatura do óleo",
"short": "Óleo",
"unit": "°C"
},
{
"key": "0B",
"name": "Pressão do coletor de admissão (MAP)",
"short": "Coletor",
"unit": "kPa"
},
{
"key": "33",
"name": "Pressão atmosférica",
"short": "Pressão atm.",
"unit": "kPa"
},
{
"key": "10",
"name": "Fluxo de ar do motor (MAF)",
"short": "Fluxo de ar",
"unit": "g/s"
},
{
"key": "0E",
"name": "Avanço de ignição",
"short": "Avanço",
"unit": "°"
},
{
"key": "5D",
"name": "Avanço da injeção",
"short": "Avanço inj.",
"unit": "°"
},
{
"key": "5E",
"name": "Consumo instantâneo",
"short": "Consumo",
"unit": "L/h"
},
{
"key": "2F",
"name": "Nível de combustível",
"short": "Tanque",
"unit": "%"
},
{
"key": "52",
"name": "Percentual de etanol",
"short": "Etanol",
"unit": "%"
},
{
"key": "0A",
"name": "Pressão de combustível",
"short": "Pressão comb.",
"unit": "kPa"
},
{
"key": "22",
"name": "Pressão do tubo de combustível (rel.)",
"short": "Pressão tubo",
"unit": "kPa"
},
{
"key": "23",
"name": "Pressão do tubo de combustível",
"short": "Pressão tubo",
"unit": "kPa"
},
{
"key": "59",
"name": "Pressão absoluta do tubo de combustível",
"short": "Pressão tubo",
"unit": "kPa"
},
{
"key": "06",
"name": "Correção curta de combustível (banco 1)",
"short": "Correção curta",
"unit": "%"
},
{
"key": "07",
"name": "Correção longa de combustível (banco 1)",
"short": "Correção longa",
"unit": "%"
},
{
"key": "08",
"name": "Correção curta de combustível (banco 2)",
"short": "Correção curta 2",
"unit": "%"
},
{
"key": "09",
"name": "Correção longa de combustível (banco 2)",
"short": "Correção longa 2",
"unit": "%"
},
{
"key": "44",
"name": "Lambda comandado",
"short": "Lambda",
"unit": ""
},
{
"key": "3C",
"name": "Temperatura do catalisador banco 1 sensor 1",
"short": "Catalisador 1.1",
"unit": "°C"
},
{
"key": "3D",
"name": "Temperatura do catalisador banco 2 sensor 1",
"short": "Catalisador 2.1",
"unit": "°C"
},
{
"key": "3E",
"name": "Temperatura do catalisador banco 1 sensor 2",
"short": "Catalisador 1.2",
"unit": "°C"
},
{
"key": "3F",
"name": "Temperatura do catalisador banco 2 sensor 2",
"short": "Catalisador 2.2",
"unit": "°C"
},
{
"key": "55",
"name": "Correção curta sonda traseira (banco 1)",
"short": "Corr. sonda tras.",
"unit": "%"
},
{
"key": "56",
"name": "Correção longa sonda traseira (banco 1)",
"short": "Corr. sonda tras.",
"unit": "%"
},
{
"key": "57",
"name": "Correção curta sonda traseira (banco 2)",
"short": "Corr. sonda tras. 2",
"unit": "%"
},
{
"key": "58",
"name": "Correção longa sonda traseira (banco 2)",
"short": "Corr. sonda tras. 2",
"unit": "%"
},
{
"key": "2C",
"name": "Recirculação de gases (EGR) comandada",
"short": "EGR",
"unit": "%"
},
{
"key": "2D",
"name": "Erro da EGR",
"short": "Erro EGR",
"unit": "%"
},
{
"key": "2E",
"name": "Purga do cânister comandada",
"short": "Purga",
"unit": "%"
},
{
"key": "32",
"name": "Pressão de vapor do cânister",
"short": "Cânister",
"unit": "Pa"
},
{
"key": "53",
"name": "Pressão absoluta de vapor do cânister",
"short": "Cânister abs.",
"unit": "kPa"
},
{
"key": "54",
"name": "Pressão de vapor do cânister (larga)",
"short": "Cânister",
"unit": "Pa"
},
{
"key": "61",
"name": "Torque pedido pelo motorista",
"short": "Torque pedido",
"unit": "%"
},
{
"key": "62",
"name": "Torque real do motor",
"short": "Torque",
"unit": "%"
},
{
"key": "63",
"name": "Torque de referência do motor",
"short": "Torque ref.",
"unit": "Nm"
},
{
"key": "5B",
"name": "Bateria do híbrido (carga)",
"short": "Bateria híbrido",
"unit": "%"
},
{
"key": "1F",
"name": "Tempo desde a partida",
"short": "Ligado",
"unit": "min"
},
{
"key": "4D",
"name": "Tempo com luz de injeção acesa",
"short": "Tempo luz",
"unit": "min"
},
{
"key": "4E",
"name": "Tempo desde que apagou os códigos",
"short": "Tempo códigos",
"unit": "min"
},
{
"key": "21",
"name": "Distância com luz de injeção acesa",
"short": "Dist. luz",
"unit": "km"
},
{
"key": "31",
"name": "Distância desde que apagou os códigos",
"short": "Dist. códigos",
"unit": "km"
},
{
"key": "30",
"name": "Aquecimentos desde que apagou os códigos",
"short": "Aquec.",
"unit": ""
},
{
"key": "01",
"name": "Códigos de erro gravados (quantidade)",
"short": "Códigos de erro",
"unit": ""
},
{
"key": "TK_AVG",
"name": "Consumo médio do tanque",
"short": "Média tanque",
"unit": "km/L"
},
{
"key": "TK_RANGE",
"name": "Autonomia estimada (tanque)",
"short": "Autonomia",
"unit": "km"
},
{
"key": "TK_LEFT",
"name": "Combustível restante (tanque)",
"short": "Restante",
"unit": "L"
},
{
"key": "TK_INST",
"name": "Consumo instantâneo",
"short": "Consumo",
"unit": "km/L"
},
{
"key": "TK_DIST",
"name": "Distância desde o tanque cheio",
"short": "Rodado",
"unit": "km"
},
{
"key": "TK_USED",
"name": "Combustível gasto desde o tanque cheio",
"short": "Gasto",
"unit": "L"
},
{
"key": "TK_GEAR",
"name": "Orientação de marcha (seta ▲ ▼ quando vale trocar)",
"short": "Marcha",
"unit": ""
},
{
"key": "TK_GEAR_IDEAL",
"name": "Marcha ideal (economia)",
"short": "Ideal",
"unit": ""
}
],
"styles": [
"Arco",
"Ponteiro clássico",
"Digital",
"Barra",
"LEDs em gomos",
"Anel neon",
"Meia-lua com ponteiro",
"Coluna vertical",
"Bloco colorido",
"Gráfico (últimos minutos)",
"Régua com marcador",
"Visor LCD retrô",
"Bloco que enche (horizontal)",
"Bloco que enche (vertical)"
],
"layouts": [
"Lado a lado",
"Destaque no centro",
"Duas linhas"
]
};
