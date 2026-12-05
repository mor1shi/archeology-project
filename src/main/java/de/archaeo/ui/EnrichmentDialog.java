package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.i18n.Messages;
import de.archaeo.integration.IntegrationService;
import de.archaeo.integration.MuseumProvider;
import de.archaeo.integration.OsmClient;
import de.archaeo.integration.WikidataClient;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Диалог обогащения памятника из Wikidata/OSM и импорта музейных коллекций. */
public final class EnrichmentDialog extends Dialog<Void> {
    private static final ExecutorService WORK = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-enrichment");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final Messages messages;
    private final IntegrationService integration;
    private final long monumentId;
    private final ComboBox<String> source = new ComboBox<>();
    private final TextField query = new TextField();
    private final ListView<Result> results = new ListView<>();
    private final Label status = new Label();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Button apply = Ui.button("", null, "primary-button");

    public EnrichmentDialog(AppContext context, AuthSession session, Messages messages, long monumentId,
                            String initialQuery) {
        this.context = context;
        this.messages = messages;
        this.monumentId = monumentId;
        CrudService crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        this.integration = new IntegrationService(crud, context.wikidataClient(), context.osmClient(),
                context.demoMuseumProvider(), context.europeanaProvider());
        setTitle(messages.get("enrich.title"));
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        source.getItems().addAll(messages.get("enrich.wikidata"), messages.get("enrich.osm"),
                messages.get("enrich.museum"));
        source.setValue(messages.get("enrich.wikidata"));
        query.setText(initialQuery == null ? "" : initialQuery);
        query.setPromptText(messages.get("enrich.query"));
        Button search = Ui.button(messages.get("enrich.search"), org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.SEARCH,
                "secondary-button");
        search.setOnAction(event -> search());
        Button importMuseum = Ui.button(messages.get("enrich.importCollection"), null, "secondary-button");
        importMuseum.setOnAction(event -> importMuseum());
        apply.setText(messages.get("enrich.apply"));
        apply.setDisable(true);
        results.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) ->
                apply.setDisable(newValue == null));
        apply.setOnAction(event -> applySelected());
        results.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(Result item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                VBox box = new VBox(2, new Label(item.title()), new Label(item.subtitle()));
                box.getChildren().get(1).getStyleClass().add("muted");
                setGraphic(box);
            }
        });
        busy.setVisible(false);
        busy.setPrefSize(20, 20);
        HBox searchRow = new HBox(8, source, query, search, busy);
        searchRow.setAlignment(Pos.CENTER_LEFT);
        VBox content = new VBox(10, searchRow, status, results, new HBox(8, apply, importMuseum));
        content.setPadding(new Insets(8));
        content.setPrefWidth(680);
        results.setPrefHeight(320);
        getDialogPane().setContent(content);
    }

    private void search() {
        String text = query.getText();
        String selected = source.getValue();
        busy.setVisible(true);
        status.setText(messages.get("enrich.loading"));
        results.getItems().clear();
        Task<List<Result>> task = new Task<>() {
            @Override
            protected List<Result> call() {
                if (messages.get("enrich.wikidata").equals(selected)) {
                    List<Result> list = new ArrayList<>();
                    for (WikidataClient.ExternalEntity entity : integration.searchWikidata(text)) {
                        list.add(new Result(entity.label(), entity.description() + " · " + entity.id(),
                                entity, null, null));
                    }
                    return list;
                }
                if (messages.get("enrich.osm").equals(selected)) {
                    List<Result> list = new ArrayList<>();
                    for (OsmClient.ExternalSite site : integration.searchOsm(text)) {
                        list.add(new Result(site.displayName(), site.type() + " · " + site.id(),
                                null, site, null));
                    }
                    return list;
                }
                List<Result> list = new ArrayList<>();
                for (MuseumProvider.MuseumItem item : integration.searchMuseum(text)) {
                    list.add(new Result(item.title(), item.museum() + " · " + item.externalCollectionId(),
                            null, null, item));
                }
                return list;
            }
        };
        task.setOnSucceeded(event -> {
            results.getItems().setAll(task.getValue());
            busy.setVisible(false);
            status.setText(messages.format("enrich.found", task.getValue().size()));
        });
        task.setOnFailed(event -> {
            busy.setVisible(false);
            status.setText(messages.get("enrich.error"));
            Ui.error(getDialogPane().getScene().getWindow(), messages.get("enrich.title"),
                    messages.get("enrich.error.text"), task.getException());
        });
        WORK.submit(task);
    }

    private void applySelected() {
        Result selected = results.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                if (selected.wikidata() != null) {
                    WikidataClient.ExternalEntity full = integration.wikidataEntity(selected.wikidata().id());
                    integration.applyWikidata(monumentId, full);
                } else if (selected.osm() != null) {
                    integration.applyOsm(monumentId, selected.osm());
                }
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            Ui.success(getDialogPane().getScene().getWindow(), messages.get("enrich.title"),
                    messages.get("enrich.applied"));
            close();
        });
        task.setOnFailed(event -> Ui.error(getDialogPane().getScene().getWindow(),
                messages.get("enrich.title"), messages.get("enrich.error.text"), task.getException()));
        WORK.submit(task);
    }

    private void importMuseum() {
        Result selected = results.getSelectionModel().getSelectedItem();
        if (selected == null || selected.museum() == null) {
            return;
        }
        Task<Long> task = new Task<>() {
            @Override
            protected Long call() {
                return integration.importMuseumCollection(selected.museum());
            }
        };
        task.setOnSucceeded(event -> Ui.success(getDialogPane().getScene().getWindow(),
                messages.get("enrich.title"), messages.get("enrich.collectionImported")));
        task.setOnFailed(event -> Ui.error(getDialogPane().getScene().getWindow(),
                messages.get("enrich.title"), messages.get("enrich.error.text"), task.getException()));
        WORK.submit(task);
    }

    private record Result(String title, String subtitle, WikidataClient.ExternalEntity wikidata,
                          OsmClient.ExternalSite osm, MuseumProvider.MuseumItem museum) {
    }
}
