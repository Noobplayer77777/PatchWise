package dev.patchwise.risk.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "patchwise.risk")
public class ChangeRiskProperties {

    private Weights weights = new Weights();

    public Weights getWeights() {
        return weights;
    }

    public void setWeights(Weights weights) {
        this.weights = weights;
    }

    public static class Weights {
        private double changedCount = 0.15;
        private double fanOut = 0.20;
        private double graphDepth = 0.15;
        private double coverageUncertainty = 0.15;
        private double historicalFailure = 0.15;
        private double recentChange = 0.10;
        private double priorPatchFailure = 0.10;

        public double getChangedCount() {
            return changedCount;
        }

        public void setChangedCount(double changedCount) {
            this.changedCount = changedCount;
        }

        public double getFanOut() {
            return fanOut;
        }

        public void setFanOut(double fanOut) {
            this.fanOut = fanOut;
        }

        public double getGraphDepth() {
            return graphDepth;
        }

        public void setGraphDepth(double graphDepth) {
            this.graphDepth = graphDepth;
        }

        public double getCoverageUncertainty() {
            return coverageUncertainty;
        }

        public void setCoverageUncertainty(double coverageUncertainty) {
            this.coverageUncertainty = coverageUncertainty;
        }

        public double getHistoricalFailure() {
            return historicalFailure;
        }

        public void setHistoricalFailure(double historicalFailure) {
            this.historicalFailure = historicalFailure;
        }

        public double getRecentChange() {
            return recentChange;
        }

        public void setRecentChange(double recentChange) {
            this.recentChange = recentChange;
        }

        public double getPriorPatchFailure() {
            return priorPatchFailure;
        }

        public void setPriorPatchFailure(double priorPatchFailure) {
            this.priorPatchFailure = priorPatchFailure;
        }
    }
}
