package de.archaeo.integration;

import java.util.List;

/** Провайдер музейных коллекций; реализации не должны требовать сеть для demo. */
public interface MuseumProvider {
    String source();

    List<MuseumItem> search(String query, int limit);

    record MuseumItem(String externalCollectionId, String title, String museum, String url,
                      String description, String externalItemId, String objectName,
                      boolean demo) {
    }
}
