package com.rafa.carhome;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import org.json.JSONObject;

/** Clima atual pela API gratuita Open-Meteo (sem cadastro nem chave). */
final class Weather {
    float temp, max, min;
    int code;
    boolean day;

    static Weather fetch(double lat, double lon) throws Exception {
        String u = String.format(Locale.ROOT,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
            + "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min"
            + "&forecast_days=1&timezone=auto", lat, lon);
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder b = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) b.append(line);
            JSONObject j = new JSONObject(b.toString());
            JSONObject cur = j.getJSONObject("current");
            JSONObject daily = j.getJSONObject("daily");
            Weather w = new Weather();
            w.temp = (float) cur.getDouble("temperature_2m");
            w.code = cur.getInt("weather_code");
            w.day = cur.optInt("is_day", 1) == 1;
            w.max = (float) daily.getJSONArray("temperature_2m_max").getDouble(0);
            w.min = (float) daily.getJSONArray("temperature_2m_min").getDouble(0);
            return w;
        } finally {
            c.disconnect();
        }
    }

    String icon() {
        if (code == 0) return day ? "☀️" : "🌙";
        if (code <= 2) return day ? "⛅" : "☁️";
        if (code == 3) return "☁️";
        if (code == 45 || code == 48) return "🌫️";
        if (code >= 51 && code <= 57) return "🌦️";
        if (code >= 61 && code <= 67) return "🌧️";
        if (code >= 71 && code <= 77) return "❄️";
        if (code >= 80 && code <= 82) return "🌧️";
        if (code >= 95) return "⛈️";
        return "🌡️";
    }

    String label() {
        if (code == 0) return "Céu limpo";
        if (code <= 2) return "Poucas nuvens";
        if (code == 3) return "Nublado";
        if (code == 45 || code == 48) return "Neblina";
        if (code >= 51 && code <= 57) return "Garoa";
        if (code >= 61 && code <= 67) return "Chuva";
        if (code >= 71 && code <= 77) return "Neve";
        if (code >= 80 && code <= 82) return "Pancadas de chuva";
        if (code >= 95) return "Tempestade";
        return "";
    }
}
