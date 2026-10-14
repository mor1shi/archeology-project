package com.example.archeologyproject;

import javafx.beans.property.*;

public class Monument {
    private final IntegerProperty id       = new SimpleIntegerProperty();
    private final StringProperty  name     = new SimpleStringProperty("");
    private final StringProperty  type     = new SimpleStringProperty("");
    private final IntegerProperty epochId  = new SimpleIntegerProperty();
    private final StringProperty  district = new SimpleStringProperty("");
    private final DoubleProperty  latitude = new SimpleDoubleProperty();
    private final DoubleProperty  longitude= new SimpleDoubleProperty();
    private final StringProperty  description = new SimpleStringProperty("");

    public Monument() {}

    public Monument(int id, String name, String type, int epochId, String district,
                    double lat, double lon, String desc) {
        this.id.set(id); this.name.set(name); this.type.set(type);
        this.epochId.set(epochId); this.district.set(district);
        this.latitude.set(lat); this.longitude.set(lon);
        this.description.set(desc);
    }

    public int getId() { return id.get(); }
    public IntegerProperty idProperty() { return id; }

    public String getName() { return name.get(); }
    public void setName(String v) { name.set(v); }
    public StringProperty nameProperty() { return name; }

    public String getType() { return type.get(); }
    public void setType(String v) { type.set(v); }
    public StringProperty typeProperty() { return type; }

    public int getEpochId() { return epochId.get(); }
    public void setEpochId(int v) { epochId.set(v); }
    public IntegerProperty epochIdProperty() { return epochId; }

    public String getDistrict() { return district.get(); }
    public void setDistrict(String v) { district.set(v); }
    public StringProperty districtProperty() { return district; }

    public double getLatitude() { return latitude.get(); }
    public void setLatitude(double v) { latitude.set(v); }
    public DoubleProperty latitudeProperty() { return latitude; }

    public double getLongitude() { return longitude.get(); }
    public void setLongitude(double v) { longitude.set(v); }
    public DoubleProperty longitudeProperty() { return longitude; }

    public String getDescription() { return description.get(); }
    public void setDescription(String v) { description.set(v); }
    public StringProperty descriptionProperty() { return description; }
}