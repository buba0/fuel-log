package fuellog;

/**
 * Display unit systems. The API always uses kilometres, litres and L/100 km; values are
 * converted only for display and converted back before they are sent to the server.
 */
public enum Units {
    METRIC("km", "L", "L/100 km", 1.0, 1.0, 0),
    US("mi", "US gal", "mpg (US)", Units.KM_PER_MILE, Units.LITERS_PER_US_GALLON, 100 * Units.LITERS_PER_US_GALLON / Units.KM_PER_MILE),
    UK("mi", "UK gal", "mpg (UK)", Units.KM_PER_MILE, Units.LITERS_PER_UK_GALLON, 100 * Units.LITERS_PER_UK_GALLON / Units.KM_PER_MILE);

    public static final double KM_PER_MILE = 1.609344;
    public static final double LITERS_PER_US_GALLON = 3.785411784;
    public static final double LITERS_PER_UK_GALLON = 4.54609;

    public final String distance;
    public final String volume;
    public final String economy;
    private final double kmPerUnit;
    private final double litersPerUnit;
    /** For mpg: mpg = factor / (L/100 km). Zero means the economy unit is L/100 km. */
    private final double economyFactor;

    Units(String distance, String volume, String economy, double kmPerUnit, double litersPerUnit, double economyFactor) {
        this.distance = distance;
        this.volume = volume;
        this.economy = economy;
        this.kmPerUnit = kmPerUnit;
        this.litersPerUnit = litersPerUnit;
        this.economyFactor = economyFactor;
    }

    public static Units parse(String name) {
        for (Units u : values()) {
            if (u.name().equalsIgnoreCase(name)) return u;
        }
        return METRIC;
    }

    public Double distance(Double km) {
        return km == null ? null : km / kmPerUnit;
    }

    public double distanceToKm(double value) {
        return value * kmPerUnit;
    }

    public Double volume(Double liters) {
        return liters == null ? null : liters / litersPerUnit;
    }

    public double volumeToLiters(double value) {
        return value * litersPerUnit;
    }

    /** Price per display volume unit from a price per litre. */
    public Double price(Double perLiter) {
        return perLiter == null ? null : perLiter * litersPerUnit;
    }

    public double priceToPerLiter(double perUnit) {
        return perUnit / litersPerUnit;
    }

    /** Cost per display distance unit from a cost per kilometre. */
    public Double costPerDistance(Double perKm) {
        return perKm == null ? null : perKm * kmPerUnit;
    }

    public Double economy(Double litersPer100Km) {
        if (litersPer100Km == null || litersPer100Km <= 0) return null;
        return economyFactor == 0 ? litersPer100Km : economyFactor / litersPer100Km;
    }

    public double economyToLitersPer100Km(double value) {
        if (value <= 0) throw new IllegalArgumentException("Economy must be positive");
        return economyFactor == 0 ? value : economyFactor / value;
    }

    /** True when a higher number is better (mpg); false for L/100 km. */
    public boolean higherEconomyIsBetter() {
        return economyFactor != 0;
    }
}
