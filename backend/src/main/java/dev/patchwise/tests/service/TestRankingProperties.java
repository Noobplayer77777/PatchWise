package dev.patchwise.tests.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "patchwise.tests.ranking")
public class TestRankingProperties {

    private double directDependencyWeight = 50.0;
    private double graphDistanceWeight = 30.0;
    private double changedSymbolCountWeight = 15.0;
    private double historicalFailureWeight = 10.0;

    public double getDirectDependencyWeight() {
        return directDependencyWeight;
    }

    public void setDirectDependencyWeight(double directDependencyWeight) {
        this.directDependencyWeight = directDependencyWeight;
    }

    public double getGraphDistanceWeight() {
        return graphDistanceWeight;
    }

    public void setGraphDistanceWeight(double graphDistanceWeight) {
        this.graphDistanceWeight = graphDistanceWeight;
    }

    public double getChangedSymbolCountWeight() {
        return changedSymbolCountWeight;
    }

    public void setChangedSymbolCountWeight(double changedSymbolCountWeight) {
        this.changedSymbolCountWeight = changedSymbolCountWeight;
    }

    public double getHistoricalFailureWeight() {
        return historicalFailureWeight;
    }

    public void setHistoricalFailureWeight(double historicalFailureWeight) {
        this.historicalFailureWeight = historicalFailureWeight;
    }
}
