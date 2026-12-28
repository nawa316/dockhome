package id.tabdock.docklauncher;

import java.util.ArrayList;
import java.util.List;

public final class Weather {
    public double temperature;
    public double apparent;
    public int humidity = -1;
    public double wind;
    public int code = -1;
    public boolean isDay = true;
    public String sunrise = "";
    public String sunset = "";
    public long fetchedAt;
    public final List<DailyForecast> forecast = new ArrayList<>();

    public static final class DailyForecast {
        public String date = ""; // yyyy-MM-dd
        public int code = -1;
        public double tempMax;
        public double tempMin;
        public int rainProb = -1;
    }
}
