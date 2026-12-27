package id.tabdock.docklauncher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public final class WeatherService {

    public interface WeatherCallback {
        void onResult(Weather weather, String error);
    }

    public interface LocationCallback {
        void onResult(String place, double lat, double lon, String error);
    }

    private static final String USER_AGENT = "DockHome/1.1 (Android)";
    private static final int TIMEOUT_MS = 15000;

    private WeatherService() {}

    public static void geocode(final String query, final LocationCallback callback) {
        new Thread(() -> {
            try {
                String url = "https://geocoding-api.open-meteo.com/v1/search?name="
                        + URLEncoder.encode(query, "UTF-8")
                        + "&count=1&language=id&format=json";
                JSONObject json = new JSONObject(download(url));
                JSONArray results = json.optJSONArray("results");
                if (results == null || results.length() == 0) {
                    callback.onResult(null, 0, 0, "Kota tidak ditemukan");
                    return;
                }
                JSONObject r = results.getJSONObject(0);
                String name = r.optString("name", query);
                String admin = r.optString("admin1", "");
                String country = r.optString("country", "");
                String place = (!admin.isEmpty() && !admin.equalsIgnoreCase(name))
                        ? (name + ", " + admin)
                        : (!country.isEmpty() ? (name + ", " + country) : name);
                callback.onResult(place, r.getDouble("latitude"), r.getDouble("longitude"), null);
            } catch (Exception e) {
                callback.onResult(null, 0, 0, friendly(e));
            }
        }, "dock-geocode").start();
    }

    public static void fetch(final double lat, final double lon, final WeatherCallback callback) {
        new Thread(() -> {
            try {
                String url = String.format(Locale.US,
                        "https://api.open-meteo.com/v1/forecast?"
                                + "latitude=%.4f&longitude=%.4f"
                                + "&current=temperature_2m,relative_humidity_2m,"
                                + "apparent_temperature,is_day,weather_code,wind_speed_10m"
                                + "&daily=sunrise,sunset&forecast_days=1"
                                + "&timezone=auto",
                        lat, lon);
                JSONObject root = new JSONObject(download(url));
                JSONObject current = root.getJSONObject("current");

                Weather w = new Weather();
                w.temperature = current.getDouble("temperature_2m");
                w.apparent = current.optDouble("apparent_temperature", w.temperature);
                w.humidity = current.optInt("relative_humidity_2m", -1);
                w.wind = current.optDouble("wind_speed_10m", 0);
                w.code = current.optInt("weather_code", -1);
                w.isDay = current.optInt("is_day", 1) == 1;
                w.fetchedAt = System.currentTimeMillis();

                JSONObject daily = root.optJSONObject("daily");
                if (daily != null) {
                    JSONArray sr = daily.optJSONArray("sunrise");
                    JSONArray ss = daily.optJSONArray("sunset");
                    if (sr != null && sr.length() > 0) w.sunrise = sr.optString(0, "");
                    if (ss != null && ss.length() > 0) w.sunset = ss.optString(0, "");
                }
                callback.onResult(w, null);
            } catch (Exception e) {
                callback.onResult(null, friendly(e));
            }
        }, "dock-weather").start();
    }

    private static String download(String url) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
            InputStream in = conn.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String friendly(Exception e) {
        if (e instanceof java.net.UnknownHostException
                || e instanceof java.net.ConnectException
                || e instanceof java.net.SocketTimeoutException) {
            return "Offline";
        }
        if (e instanceof JSONException) return "Data cuaca tidak valid";
        return "Gagal memuat cuaca";
    }
}
