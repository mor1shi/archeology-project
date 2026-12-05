package de.archaeo.ui.map;

import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.geometry.Point2D;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

/** JavaFX Canvas: Германия, 16 земель, сетка, города, маркеры и кластеры. */
public final class StaticMapCanvas extends Canvas {
    private final MapViewport viewport = new MapViewport();
    private List<MapMarker> markers = List.of();
    private List<MarkerClusterer.Cluster> clusters = List.of();
    private LongConsumer onOpen = ignored -> {
    };
    private Long selectedId;
    private boolean dark;
    private double dragX;
    private double dragY;
    private double pressX;
    private double pressY;
    private boolean dragged;
    private final Tooltip tooltip = new Tooltip();

    public StaticMapCanvas() {
        setFocusTraversable(true);
        tooltip.setShowDelay(Duration.millis(120));
        widthProperty().addListener((observable, oldValue, newValue) -> draw());
        heightProperty().addListener((observable, oldValue, newValue) -> draw());
        setOnMouseMoved(event -> hover(event.getX(), event.getY()));
        setOnMouseExited(event -> tooltip.hide());
        setOnMousePressed(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                pressX = event.getX();
                pressY = event.getY();
                dragX = event.getX();
                dragY = event.getY();
                dragged = false;
            }
        });
        setOnMouseDragged(event -> {
            if (event.isPrimaryButtonDown()) {
                double dx = event.getX() - dragX;
                double dy = event.getY() - dragY;
                if (Math.abs(event.getX() - pressX) + Math.abs(event.getY() - pressY) > 3) {
                    dragged = true;
                }
                tooltip.hide();
                viewport.pan(dx, dy, getWidth(), getHeight());
                dragX = event.getX();
                dragY = event.getY();
                draw();
            }
        });
        setOnMouseClicked(event -> {
            if (dragged) {
                return;
            }
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                viewport.zoomAt(2, event.getX(), event.getY(), getWidth(), getHeight());
                draw();
                return;
            }
            if (event.getButton() == MouseButton.PRIMARY) {
                MarkerClusterer.Cluster hit = hit(event.getX(), event.getY());
                if (hit != null) {
                    if (hit.size() == 1) {
                        selectedId = hit.markers().get(0).id();
                        onOpen.accept(selectedId);
                    } else {
                        viewport.zoomAt(1.8, hit.x(), hit.y(), getWidth(), getHeight());
                    }
                    draw();
                }
            }
        });
        setOnScroll(event -> {
            tooltip.hide();
            double delta = event.getDeltaY();
            if (delta == 0) {
                delta = event.getDeltaX();
            }
            if (delta == 0) {
                return;
            }
            // Один щелчок колеса увеличивает масштаб так же заметно, как кнопка
            // «+», но в отличие от неё сохраняет точку под курсором.
            double factor = delta > 0 ? 1.5 : 1 / 1.5;
            viewport.zoomAt(factor, event.getX(), event.getY(), getWidth(), getHeight());
            draw();
            event.consume();
        });
    }

    public void setMarkers(List<MapMarker> markers) {
        this.markers = markers == null ? List.of() : List.copyOf(markers);
        draw();
    }

    public void setOnOpen(LongConsumer onOpen) {
        this.onOpen = onOpen == null ? ignored -> {
        } : onOpen;
    }

    public void setSelectedId(Long selectedId) {
        this.selectedId = selectedId;
        draw();
    }

    public void setDark(boolean dark) {
        this.dark = dark;
        draw();
    }

    public void zoomIn() {
        viewport.zoomAt(1.4, getWidth() / 2, getHeight() / 2, getWidth(), getHeight());
        draw();
    }

    public void zoomOut() {
        viewport.zoomAt(1 / 1.4, getWidth() / 2, getHeight() / 2, getWidth(), getHeight());
        draw();
    }

    public void resetView() {
        viewport.reset();
        draw();
    }

    public MapViewport viewport() {
        return viewport;
    }

    public void draw() {
        double width = Math.min(getWidth(), 8000);
        double height = Math.min(getHeight(), 6000);
        if (width <= 0 || height <= 0) {
            return;
        }
        GraphicsContext g = getGraphicsContext2D();
        Color background = dark ? Color.web("#26231D") : Color.web("#EDEBE3");
        Color land = dark ? Color.web("#34312A") : Color.web("#E1DED5");
        Color border = dark ? Color.web("#7A735F") : Color.web("#A59E88");
        Color grid = dark ? Color.web("#3D3A30") : Color.web("#DDD8C9");
        Color label = dark ? Color.web("#B8B09C") : Color.web("#6F6A5A");
        g.setFill(background);
        g.fillRect(0, 0, width, height);
        drawGrid(g, width, height, grid, label);
        drawStates(g, land, border);
        drawCities(g, label);
        clusters = MarkerClusterer.cluster(markers, viewport, width, height);
        drawClusters(g);
        drawScale(g, width, height, label);
    }

    private void drawGrid(GraphicsContext g, double width, double height, Color grid, Color label) {
        g.setStroke(grid);
        g.setLineWidth(0.7);
        g.setFont(Font.font("Segoe UI", 9));
        double step = viewport.scale() >= 8 ? 0.5 : viewport.scale() >= 4 ? 1 : 2;
        for (double lat = 47; lat <= 56; lat += step) {
            double[] a = viewport.toScreen(lat, 5.8, width, height);
            double[] b = viewport.toScreen(lat, 15.1, width, height);
            g.strokeLine(a[0], a[1], b[0], b[1]);
            g.setFill(label);
            g.fillText(String.format(java.util.Locale.ROOT, "%.0f°", lat), Math.max(4, a[0]), a[1] - 3);
        }
        for (double lon = 6; lon <= 15; lon += step) {
            double[] a = viewport.toScreen(47.2, lon, width, height);
            double[] b = viewport.toScreen(55.1, lon, width, height);
            g.strokeLine(a[0], a[1], b[0], b[1]);
            g.setFill(label);
            g.fillText(String.format(java.util.Locale.ROOT, "%.0f°", lon), a[0] + 3, Math.max(10, b[1]));
        }
    }

    private void drawStates(GraphicsContext g, Color land, Color border) {
        for (GeoLoader.StateShape state : GeoLoader.states()) {
            for (List<GeoLoader.GeoPoint> polygon : state.polygons()) {
                if (polygon.size() < 3) {
                    continue;
                }
                g.beginPath();
                boolean first = true;
                for (GeoLoader.GeoPoint point : polygon) {
                    double[] screen = viewport.toScreen(point.lat(), point.lon(), getWidth(), getHeight());
                    if (first) {
                        g.moveTo(screen[0], screen[1]);
                        first = false;
                    } else {
                        g.lineTo(screen[0], screen[1]);
                    }
                }
                g.closePath();
                g.setFill(land);
                g.fill();
                g.setStroke(border);
                g.setLineWidth(1);
                g.stroke();
            }
        }
    }

    private void drawCities(GraphicsContext g, Color label) {
        g.setFont(Font.font("Segoe UI", 10));
        for (GeoLoader.City city : GeoLoader.cities()) {
            double[] screen = viewport.toScreen(city.lat(), city.lon(), getWidth(), getHeight());
            if (screen[0] < -40 || screen[1] < -20 || screen[0] > getWidth() + 40 || screen[1] > getHeight() + 20) {
                continue;
            }
            g.setFill(Color.web("#6F7F5E"));
            g.fillOval(screen[0] - 2.5, screen[1] - 2.5, 5, 5);
            g.setFill(label);
            g.fillText(city.name(), screen[0] + 5, screen[1] + 3);
        }
    }

    private void drawClusters(GraphicsContext g) {
        for (MarkerClusterer.Cluster cluster : clusters) {
            if (cluster.size() == 1) {
                MapMarker marker = cluster.markers().get(0);
                Color color = colorFor(marker.type());
                double radius = selectedId != null && marker.id() == selectedId ? 8 : 6;
                g.setFill(Color.WHITE);
                g.fillOval(cluster.x() - radius - 1.5, cluster.y() - radius - 1.5,
                        radius * 2 + 3, radius * 2 + 3);
                g.setFill(color);
                g.fillOval(cluster.x() - radius, cluster.y() - radius, radius * 2, radius * 2);
                if (selectedId != null && marker.id() == selectedId) {
                    g.setStroke(Color.web("#926033"));
                    g.setLineWidth(2);
                    g.strokeOval(cluster.x() - radius - 3, cluster.y() - radius - 3,
                            radius * 2 + 6, radius * 2 + 6);
                }
            } else {
                g.setFill(Color.web("#BF9959"));
                g.fillOval(cluster.x() - 15, cluster.y() - 15, 30, 30);
                g.setStroke(Color.WHITE);
                g.setLineWidth(1.5);
                g.strokeOval(cluster.x() - 15, cluster.y() - 15, 30, 30);
                g.setFill(Color.WHITE);
                g.setFont(Font.font("Segoe UI", FontWeight.BOLD, 11));
                g.fillText(String.valueOf(cluster.size()), cluster.x() - 4, cluster.y() + 4);
            }
        }
    }

    private void drawScale(GraphicsContext g, double width, double height, Color label) {
        g.setFill(label);
        g.setFont(Font.font("Segoe UI", 10));
        double km = 100;
        double pxPerLon = Math.abs(viewport.toScreen(51, 10, width, height)[0]
                - viewport.toScreen(51, 11, width, height)[0]);
        double length = Math.min(width * 0.28, km * pxPerLon / 75);
        double x = width - length - 18;
        double y = height - 22;
        g.setStroke(label);
        g.setLineWidth(1.5);
        g.strokeLine(x, y, x + length, y);
        g.strokeLine(x, y - 4, x, y + 4);
        g.strokeLine(x + length, y - 4, x + length, y + 4);
        g.fillText("100 км", x, y - 6);
    }

    private Color colorFor(String type) {
        if (type == null) {
            return Color.web("#BF9959");
        }
        return switch (type) {
            case "Городище" -> Color.web("#B5533C");
            case "Поселение" -> Color.web("#6F7F5E");
            case "Могильник" -> Color.web("#8C6A43");
            case "Археологический памятник" -> Color.web("#A59E88");
            default -> Color.web("#BF9959");
        };
    }

    private void hover(double x, double y) {
        MarkerClusterer.Cluster hit = hit(x, y);
        if (hit == null) {
            tooltip.hide();
            return;
        }
        if (hit.size() == 1) {
            MapMarker marker = hit.markers().get(0);
            tooltip.setText(marker.name() + "\n" + marker.epoch() + " · " + marker.district());
        } else {
            tooltip.setText(hit.size() + " памятников");
        }
        Point2D screen = localToScreen(x, y);
        if (screen == null) {
            return;
        }
        double screenX = screen.getX() + 12;
        double screenY = screen.getY() + 12;
        if (!tooltip.isShowing()) {
            tooltip.show(this, screenX, screenY);
        } else {
            tooltip.setAnchorX(screenX);
            tooltip.setAnchorY(screenY);
        }
    }

    private MarkerClusterer.Cluster hit(double x, double y) {
        for (MarkerClusterer.Cluster cluster : clusters) {
            if (cluster.hit(x, y)) {
                return cluster;
            }
        }
        return null;
    }
}
