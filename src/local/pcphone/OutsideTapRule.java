package local.pcphone;

final class OutsideTapRule {

    private OutsideTapRule() {
    }

    static boolean collapsesPanel(boolean touchOutsidePanel, boolean panelExpanded) {
        return touchOutsidePanel && panelExpanded;
    }
}
