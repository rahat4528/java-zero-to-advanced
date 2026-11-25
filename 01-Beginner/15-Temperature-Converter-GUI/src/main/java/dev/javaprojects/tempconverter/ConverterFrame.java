package dev.javaprojects.tempconverter;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Swing temperature converter window linking °C, °F, K, and °R fields live with feedback-loop
 * guarding, precision spinner, presets, swap, clear, and clipboard copy.
 */
public final class ConverterFrame extends JFrame {
  private static final long serialVersionUID = 1L;
  private static final Color ERROR_RED = new Color(185, 28, 28);
  private static final Color OK_TEXT = new Color(30, 64, 175);

  private final transient Map<TemperatureConverter.Scale, JTextField> fields =
      new EnumMap<>(TemperatureConverter.Scale.class);
  private final JSpinner precisionSpinner = new JSpinner(new SpinnerNumberModel(2, 0, 6, 1));
  private final JLabel statusLabel = new JLabel("Enter any temperature value.");
  private final JComboBox<String> presetCombo =
      new JComboBox<>(
          new String[] {
            "Presets...",
            "Water Freezes (0 °C)",
            "Water Boils (100 °C)",
            "Body Temp (37 °C)",
            "Absolute Zero (-273.15 °C)"
          });

  private TemperatureConverter.Scale activeSource = TemperatureConverter.Scale.CELSIUS;
  private TemperatureConverter.Scale previousSource = TemperatureConverter.Scale.FAHRENHEIT;
  private boolean updating;

  /** Constructs the Swing temperature converter window initialized to 0 °C. */
  public ConverterFrame() {
    super("Temperature Converter GUI");
    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

    JPanel root = new JPanel(new BorderLayout(12, 12));
    root.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));

    JPanel grid = new JPanel(new GridLayout(4, 2, 10, 10));
    addScaleRow(grid, "Celsius (°C):", TemperatureConverter.Scale.CELSIUS);
    addScaleRow(grid, "Fahrenheit (°F):", TemperatureConverter.Scale.FAHRENHEIT);
    addScaleRow(grid, "Kelvin (K):", TemperatureConverter.Scale.KELVIN);
    addScaleRow(grid, "Rankine (°R):", TemperatureConverter.Scale.RANKINE);
    root.add(grid, BorderLayout.CENTER);

    JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    controls.add(new JLabel("Precision:"));
    controls.add(precisionSpinner);
    controls.add(presetCombo);

    JButton swapBtn = new JButton("Swap");
    JButton clearBtn = new JButton("Clear");
    JButton copyBtn = new JButton("Copy Result");
    controls.add(swapBtn);
    controls.add(clearBtn);
    controls.add(copyBtn);

    JPanel bottom = new JPanel(new BorderLayout(4, 8));
    bottom.add(controls, BorderLayout.NORTH);
    statusLabel.setForeground(OK_TEXT);
    bottom.add(statusLabel, BorderLayout.SOUTH);
    root.add(bottom, BorderLayout.SOUTH);

    setContentPane(root);
    wireActions(swapBtn, clearBtn, copyBtn);
    setCelsiusText("0");
    pack();
    setMinimumSize(getSize());
    setLocationRelativeTo(null);
  }

  /** Sets the Celsius text programmatically as if edited by a user. */
  public void setCelsiusText(String text) {
    fields.get(TemperatureConverter.Scale.CELSIUS).setText(text);
  }

  /** Returns the current text displayed in the Fahrenheit field. */
  public String getFahrenheitText() {
    return fields.get(TemperatureConverter.Scale.FAHRENHEIT).getText();
  }

  /** Returns the current text displayed in the Kelvin field. */
  public String getKelvinText() {
    return fields.get(TemperatureConverter.Scale.KELVIN).getText();
  }

  /** Returns the current status/validation banner text. */
  public String getStatusText() {
    return statusLabel.getText();
  }

  /** Returns the status banner text color. */
  public Color getStatusColor() {
    return statusLabel.getForeground();
  }

  private void addScaleRow(JPanel grid, String label, TemperatureConverter.Scale scale) {
    JTextField field = new JTextField(16);
    fields.put(scale, field);
    grid.add(new JLabel(label));
    grid.add(field);

    field
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(DocumentEvent e) {
                onFieldChanged(scale);
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                onFieldChanged(scale);
              }

              @Override
              public void changedUpdate(DocumentEvent e) {
                onFieldChanged(scale);
              }
            });
  }

  private void onFieldChanged(TemperatureConverter.Scale source) {
    if (updating) {
      return;
    }
    if (source != activeSource) {
      previousSource = activeSource;
      activeSource = source;
    }
    recalculateFrom(source);
  }

  private void recalculateFrom(TemperatureConverter.Scale source) {
    String raw = fields.get(source).getText().trim();
    if (raw.isEmpty() || "-".equals(raw) || ".".equals(raw) || "-.".equals(raw)) {
      if (raw.isEmpty()) {
        clearOtherFields(source);
        statusLabel.setForeground(OK_TEXT);
        statusLabel.setText("Enter any temperature value.");
      }
      return;
    }
    double parsed;
    try {
      parsed = Double.parseDouble(raw);
    } catch (NumberFormatException ex) {
      statusLabel.setForeground(ERROR_RED);
      statusLabel.setText("Invalid number in " + source.symbol() + ": '" + raw + "'");
      return;
    }

    try {
      TemperatureConverter.TemperatureReading reading =
          TemperatureConverter.convertFrom(source, parsed);
      int precision = ((Number) precisionSpinner.getValue()).intValue();
      updating = true;
      try {
        for (TemperatureConverter.Scale target : TemperatureConverter.Scale.values()) {
          if (target != source) {
            fields
                .get(target)
                .setText(TemperatureConverter.format(reading.valueFor(target), precision));
          }
        }
      } finally {
        updating = false;
      }
      statusLabel.setForeground(OK_TEXT);
      statusLabel.setText(reading.formatSummary(precision));
    } catch (IllegalArgumentException ex) {
      statusLabel.setForeground(ERROR_RED);
      statusLabel.setText(ex.getMessage());
    }
  }

  private void clearOtherFields(TemperatureConverter.Scale keep) {
    updating = true;
    try {
      for (Map.Entry<TemperatureConverter.Scale, JTextField> entry : fields.entrySet()) {
        if (entry.getKey() != keep) {
          entry.getValue().setText("");
        }
      }
    } finally {
      updating = false;
    }
  }

  private void wireActions(JButton swapBtn, JButton clearBtn, JButton copyBtn) {
    precisionSpinner.addChangeListener(e -> recalculateFrom(activeSource));

    presetCombo.addActionListener(
        e -> {
          int idx = presetCombo.getSelectedIndex();
          String targetCelsius =
              switch (idx) {
                case 1 -> "0";
                case 2 -> "100";
                case 3 -> "37";
                case 4 -> "-273.15";
                default -> null;
              };
          if (targetCelsius != null) {
            setCelsiusText(targetCelsius);
            presetCombo.setSelectedIndex(0);
          }
        });

    clearBtn.addActionListener(
        e -> {
          updating = true;
          try {
            for (JTextField f : fields.values()) {
              f.setText("");
            }
          } finally {
            updating = false;
          }
          statusLabel.setForeground(OK_TEXT);
          statusLabel.setText("Cleared.");
        });

    swapBtn.addActionListener(
        e -> {
          TemperatureConverter.Scale from = activeSource;
          TemperatureConverter.Scale to =
              (previousSource == null || previousSource == from)
                  ? TemperatureConverter.Scale.FAHRENHEIT
                  : previousSource;
          String val = fields.get(from).getText().trim();
          if (!val.isEmpty()) {
            previousSource = from;
            activeSource = to;
            fields.get(to).setText(val);
          }
        });

    copyBtn.addActionListener(
        e -> {
          String summary = Objects.requireNonNullElse(statusLabel.getText(), "");
          Toolkit.getDefaultToolkit()
              .getSystemClipboard()
              .setContents(new StringSelection(summary), null);
          statusLabel.setForeground(OK_TEXT);
          statusLabel.setText("Copied: " + summary);
        });
  }
}
