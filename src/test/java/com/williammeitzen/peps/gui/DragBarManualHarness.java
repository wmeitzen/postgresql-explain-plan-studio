package com.williammeitzen.peps.gui;

import java.awt.BorderLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Visible 10-query window so a drag of the real bars can be watched. */
public final class DragBarManualHarness {
	public static void main(String[] args) {
		SwingUtilities.invokeLater(() -> {
			BatchResultsHost host = new BatchResultsHost();
			host.showGroups(models(10));
			JLabel readout = new JLabel(text(host));
			readout.setFont(readout.getFont().deriveFont(Font.BOLD, 16f));
			JFrame frame = new JFrame("PEPS drag bars");
			frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
			frame.add(readout, BorderLayout.NORTH);
			frame.add(new JScrollPane(host), BorderLayout.CENTER);
			frame.setSize(1100, 760);
			frame.setLocation(30, 30);
			frame.setAlwaysOnTop(true);
			new Timer(150, e -> {
				readout.setText(text(host));
				frame.setTitle("PEPS drag bars  " + text(host));
			}).start();
			frame.setVisible(true);
		});
	}

	private static String text(BatchResultsHost host) {
		StringBuilder builder = new StringBuilder("heights");
		for (int i = 0; i < host.getGroupCount(); i++) {
			builder.append(' ').append(i + 1).append('=').append(host.getGroupHeight(i));
		}
		return builder.toString();
	}

	private static List<BatchResultsHost.BatchGroupModel> models(int count) {
		List<BatchResultsHost.BatchGroupModel> models = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			BatchResultsHost.BatchGroupModel model = new BatchResultsHost.BatchGroupModel();
			int kind = i % 4;
			if (kind == 0) {
				model.label = (i + 1) + "  set search_path = mgd, public";
				model.statusOnly = true;
				model.statusMessage = "SET 0";
			} else if (kind == 1) {
				model.label = (i + 1) + "  insert into orders";
				model.statusOnly = true;
				model.statusMessage = "INSERT 0 3";
			} else if (kind == 2) {
				model.label = (i + 1) + "  delete from orders";
				model.statusOnly = true;
				model.statusMessage = "DELETE 1";
			} else {
				model.label = (i + 1) + "  explain all_cellline_view";
				model.planText = "{ \"Plan\": { \"Node Type\": \"Hash Join\" } }";
				model.planTabTitle = "JSON Explain Plan";
				model.showDiagramTab = true;
				model.selectTab = "Diagram";
			}
			models.add(model);
		}
		return models;
	}
}
