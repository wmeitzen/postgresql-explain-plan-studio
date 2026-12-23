package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.FontMetrics;

import javax.swing.JComboBox;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

/** The closed Line Thickness combo must fit "Actual vs Estimated Rows Ratio". */
class LineThicknessComboWidthTest {

	@Test
	void lineThicknessComboFitsRowsRatioLabel() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			PlanDiagramToolbar toolbar = new PlanDiagramToolbar();
			JComboBox<?> combo = findCombo(toolbar);
			assertNotNull(combo);
			FontMetrics metrics = combo.getFontMetrics(combo.getFont());
			int labelWidth = metrics.stringWidth("Actual vs Estimated Rows Ratio");
			assertTrue(combo.getPreferredSize().width >= labelWidth + 28,
					"combo width " + combo.getPreferredSize().width + " clips label width " + labelWidth);
		});
	}

	private static JComboBox<?> findCombo(PlanDiagramToolbar toolbar) {
		for (Component child : toolbar.getComponents()) {
			if (child instanceof JComboBox && "lineThicknessCombo".equals(child.getName())) {
				return (JComboBox<?>) child;
			}
		}
		return null;
	}
}
