package de.vornfahren.demo;

import de.vornfahren.tree.TreeService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Optional beim Start: legt den Beispielstammbaum an, wenn noch kein Stammbaum existiert (vornfahren.sample-data.enabled). */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "vornfahren.sample-data.enabled", havingValue = "true")
class SampleDataRunner implements ApplicationRunner {

    private final SampleDataService sampleData;
    private final TreeService trees;

    SampleDataRunner(SampleDataService sampleData, TreeService trees) {
        this.sampleData = sampleData;
        this.trees = trees;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (trees.isEmpty()) {
            sampleData.create();
        }
    }
}
