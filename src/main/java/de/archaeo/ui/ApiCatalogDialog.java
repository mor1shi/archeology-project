package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.Option;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.i18n.Messages;
import de.archaeo.integration.IntegrationService;
import de.archaeo.integration.WikidataClient;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Поиск памятников и артефактов Германии в Wikidata и добавление выбранного
 * объекта в локальную БД либо применение к уже открытой карточке.
 */
public final class ApiCatalogDialog extends Dialog<Void> {
    private static final ExecutorService WORK = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-api-catalog");
        thread.setDaemon(true);
        return thread;
    });

    private final Messages messages;
    private final IntegrationService integration;
    private final Long targetId;
    private final Runnable onChanged;
    private final ComboBox<TypeChoice> type = new ComboBox<>();
    private final TextField query = new TextField();
    private final CheckBox onlyWithImage = new CheckBox();
    private final CheckBox onlyWithCoordinates = new CheckBox();
    private final ComboBox<Option> epoch = new ComboBox<>();
    private final ComboBox<Option> excavation = new ComboBox<>();
    private final TableView<WikidataClient.ExternalEntity> results = new TableView<>();
    private final Label status = new Label();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Button importButton;
    private EntityType selectedType;

    public ApiCatalogDialog(AppContext context, AuthSession session, Messages messages,
                            EntityType initialType, Long targetId, Runnable onChanged) {
        this.messages = messages;
        this.targetId = targetId;
        this.onChanged = onChanged;
        CrudService crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        this.integration = new IntegrationService(crud, context.wikidataClient(), context.osmClient(),
                context.demoMuseumProvider(), context.europeanaProvider());
        this.selectedType = initialType;
        setTitle(messages.get("api.title") + " — " + messages.get(initialType == EntityType.ARTIFACT
                ? "api.type.artifacts" : "api.type.monuments"));
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        setResizable(true);
        getDialogPane().setContent(content());
        getDialogPane().setMinWidth(1000);
        getDialogPane().setPrefWidth(1000);
        getDialogPane().setPrefHeight(760);

        type.getItems().setAll(
                new TypeChoice(EntityType.MONUMENT, messages.get("api.type.monuments")),
                new TypeChoice(EntityType.ARTIFACT, messages.get("api.type.artifacts")));
        type.setValue(type.getItems().stream()
                .filter(choice -> choice.type() == selectedType).findFirst().orElse(type.getItems().get(0)));
        type.setDisable(targetId != null);
        type.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue != null) {
                selectedType = newValue.type();
                setTitle(messages.get("api.title") + " — " + messages.get(
                        selectedType == EntityType.ARTIFACT ? "api.type.artifacts" : "api.type.monuments"));
                updateTargetFields();
                search();
            }
        });

        importButton = Ui.button(messages.get(targetId == null ? "api.import" : "api.apply"),
                targetId == null ? FontAwesomeSolid.PLUS : FontAwesomeSolid.CHECK, "primary-button");
        importButton.setDisable(true);
        importButton.setOnAction(event -> importSelected());
        results.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) ->
                importButton.setDisable(newValue == null));
        contentButtons();

        loadTargets(crud);
        updateTargetFields();
        Platform.runLater(this::search);
    }

    private VBox content() {
        type.setPrefWidth(170);
        query.setPromptText(messages.get("api.search"));
        query.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(query, Priority.ALWAYS);
        query.setOnAction(event -> search());
        Button find = Ui.button(messages.get("api.find"), FontAwesomeSolid.SEARCH, "secondary-button");
        find.setOnAction(event -> search());
        onlyWithImage.setText(messages.get("api.withImage"));
        onlyWithCoordinates.setText(messages.get("api.withCoordinates"));
        busy.setVisible(false);
        busy.setPrefSize(20, 20);
        HBox searchRow = new HBox(8, type, query, find, busy);
        searchRow.setAlignment(Pos.CENTER_LEFT);

        epoch.setPromptText(messages.get("api.epoch"));
        excavation.setPromptText(messages.get("api.excavation"));
        epoch.getStyleClass().add("filter-chip");
        excavation.getStyleClass().add("filter-chip");
        epoch.setPrefWidth(220);
        excavation.setPrefWidth(280);
        HBox filters = new HBox(10, onlyWithImage, onlyWithCoordinates, epoch, excavation, status);
        filters.setAlignment(Pos.CENTER_LEFT);

        results.getStyleClass().add("data-table");
        results.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        results.setPlaceholder(new Label(messages.get("api.empty")));
        TableColumn<WikidataClient.ExternalEntity, String> name = new TableColumn<>(
                messages.get("api.columns.name"));
        name.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().label()));
        name.setPrefWidth(280);
        TableColumn<WikidataClient.ExternalEntity, String> qid = new TableColumn<>(
                messages.get("api.columns.id"));
        qid.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().id()));
        qid.setPrefWidth(120);
        TableColumn<WikidataClient.ExternalEntity, String> description = new TableColumn<>(
                messages.get("api.columns.description"));
        description.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().description()));
        description.setPrefWidth(360);
        TableColumn<WikidataClient.ExternalEntity, String> image = new TableColumn<>(
                messages.get("api.columns.image"));
        image.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().imageUrl() == null ? "—" : "✓"));
        image.setPrefWidth(70);
        results.getColumns().addAll(name, qid, description, image);
        results.setPrefHeight(430);

        VBox box = new VBox(10, searchRow, filters, results);
        box.setPadding(new Insets(8));
        return box;
    }

    private void contentButtons() {
        VBox content = (VBox) getDialogPane().getContent();
        HBox actions = new HBox(10, importButton,
                new Label(messages.get(targetId == null ? "api.sourceHint" : "api.targetHint")));
        actions.setAlignment(Pos.CENTER_LEFT);
        content.getChildren().add(actions);
    }

    private void loadTargets(CrudService crud) {
        Task<List<Option>[]> task = new Task<>() {
            @Override
            @SuppressWarnings("unchecked")
            protected List<Option>[] call() {
                return new List[]{crud.options(EntityType.EPOCH), crud.options(EntityType.EXCAVATION)};
            }
        };
        task.setOnSucceeded(event -> {
            List<Option>[] lists = task.getValue();
            epoch.getItems().setAll(lists[0]);
            if (!lists[0].isEmpty()) {
                epoch.setValue(lists[0].get(0));
            }
            excavation.getItems().setAll(lists[1]);
            if (!lists[1].isEmpty()) {
                excavation.setValue(lists[1].get(0));
            }
            updateTargetFields();
        });
        WORK.submit(task);
    }

    private void updateTargetFields() {
        boolean monument = selectedType == EntityType.MONUMENT;
        boolean create = targetId == null;
        // Эпоху можно менять и при применении к уже открытой карточке.
        epoch.setVisible(true);
        epoch.setManaged(true);
        excavation.setVisible(create && !monument);
        excavation.setManaged(create && !monument);
    }

    private void search() {
        if (busy.isVisible()) {
            return;
        }
        busy.setVisible(true);
        status.setText(messages.get("api.loading"));
        String text = query.getText() == null ? "" : query.getText().trim();
        boolean withImage = onlyWithImage.isSelected();
        EntityType requested = selectedType;
        Task<List<WikidataClient.ExternalEntity>> task = new Task<>() {
            @Override
            protected List<WikidataClient.ExternalEntity> call() {
                return requested == EntityType.ARTIFACT
                        ? integration.searchGermanArtifacts(text, withImage)
                        : integration.searchGermanMonuments(text, withImage);
            }
        };
        task.setOnSucceeded(event -> {
            busy.setVisible(false);
            boolean withCoordinates = onlyWithCoordinates.isSelected();
            java.util.List<WikidataClient.ExternalEntity> items = withCoordinates
                    ? task.getValue().stream()
                    .filter(item -> item.latitude() != null && item.longitude() != null)
                    .toList()
                    : task.getValue();
            results.getItems().setAll(items);
            status.setText(messages.format("api.found", items.size()));
        });
        task.setOnFailed(event -> {
            busy.setVisible(false);
            status.setText(messages.get("api.error"));
            Ui.error(getDialogPane().getScene().getWindow(), messages.get("api.error"),
                    messages.get("api.error.text"), task.getException());
        });
        WORK.submit(task);
    }

    private void importSelected() {
        WikidataClient.ExternalEntity entity = results.getSelectionModel().getSelectedItem();
        if (entity == null) {
            status.setText(messages.get("api.select"));
            return;
        }
        if (targetId == null) {
            if (selectedType == EntityType.MONUMENT && epoch.getValue() == null) {
                status.setText(messages.get("api.needEpoch"));
                return;
            }
            if (selectedType == EntityType.ARTIFACT && excavation.getValue() == null) {
                status.setText(messages.get("api.needExcavation"));
                return;
            }
        }
        importButton.setDisable(true);
        status.setText(messages.get("api.loading"));
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                Object epochId = epoch.getValue() == null ? null : epoch.getValue().id();
                if (targetId != null) {
                    if (selectedType == EntityType.ARTIFACT) {
                        integration.applyArtifactWikidata(targetId, entity, epochId);
                    } else {
                        integration.applyWikidata(targetId, entity, epochId);
                    }
                } else if (selectedType == EntityType.ARTIFACT) {
                    integration.importArtifact(entity, excavation.getValue().id(), epochId);
                } else {
                    integration.importMonument(entity, epoch.getValue().id());
                }
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            status.setText(messages.get(targetId == null ? "api.imported" : "api.applied"));
            importButton.setDisable(false);
            if (onChanged != null) {
                onChanged.run();
            }
        });
        task.setOnFailed(event -> {
            importButton.setDisable(false);
            status.setText(Ui.rootMessage(task.getException()));
            Ui.error(getDialogPane().getScene().getWindow(), messages.get("api.error"),
                    Ui.rootMessage(task.getException()), task.getException());
        });
        WORK.submit(task);
    }

    private record TypeChoice(EntityType type, String label) {
        @Override
        public String toString() {
            return label;
        }
    }
}
