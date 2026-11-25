package dev.javaprojects.tempconverter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class TemperatureConverterTest {
  @Test
  void convertsKnownTableValuesAndAbsoluteZero() {
    TemperatureConverter.TemperatureReading absZero =
        TemperatureConverter.convertFrom(TemperatureConverter.Scale.CELSIUS, -273.15);
    assertEquals(0.0, absZero.kelvin(), 1e-9);
    assertEquals(0.0, absZero.rankine(), 1e-9);
    assertEquals(-459.67, absZero.fahrenheit(), 1e-6);

    TemperatureConverter.TemperatureReading freeze =
        TemperatureConverter.convertFrom(TemperatureConverter.Scale.CELSIUS, 0.0);
    assertEquals(32.0, freeze.fahrenheit(), 1e-9);
    assertEquals(273.15, freeze.kelvin(), 1e-9);
    assertEquals(491.67, freeze.rankine(), 1e-6);

    TemperatureConverter.TemperatureReading boil =
        TemperatureConverter.convertFrom(TemperatureConverter.Scale.CELSIUS, 100.0);
    assertEquals(212.0, boil.fahrenheit(), 1e-9);
    assertEquals(373.15, boil.kelvin(), 1e-9);
  }

  @Test
  void rejectsBelowAbsoluteZeroAcrossAllScales() {
    assertThrows(
        IllegalArgumentException.class,
        () -> TemperatureConverter.convertFrom(TemperatureConverter.Scale.CELSIUS, -273.16));
    assertThrows(
        IllegalArgumentException.class,
        () -> TemperatureConverter.convertFrom(TemperatureConverter.Scale.KELVIN, -0.01));
    assertThrows(
        IllegalArgumentException.class,
        () -> TemperatureConverter.convertFrom(TemperatureConverter.Scale.FAHRENHEIT, -460.0));
    assertThrows(
        IllegalArgumentException.class,
        () -> TemperatureConverter.convertFrom(TemperatureConverter.Scale.RANKINE, -0.1));
  }

  @Test
  void roundTripsAcrossAllScalePairsWithinTolerance() {
    double[] samplesC = {-200.0, -40.0, 0.0, 37.0, 100.0, 1234.56};
    for (double c : samplesC) {
      TemperatureConverter.TemperatureReading base =
          TemperatureConverter.convertFrom(TemperatureConverter.Scale.CELSIUS, c);
      for (TemperatureConverter.Scale scale : TemperatureConverter.Scale.values()) {
        TemperatureConverter.TemperatureReading back =
            TemperatureConverter.convertFrom(scale, base.valueFor(scale));
        assertEquals(c, back.celsius(), 1e-9);
      }
    }
  }

  @Test
  void uiTestTypingIntoCelsiusUpdatesFahrenheitAndGuardsAbsoluteZero() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");
    SwingUtilities.invokeAndWait(
        () -> {
          ConverterFrame frame = new ConverterFrame();
          frame.setCelsiusText("100");
          assertEquals("212.00", frame.getFahrenheitText());
          assertEquals("373.15", frame.getKelvinText());

          frame.setCelsiusText("-300");
          assertTrue(frame.getStatusText().contains("Below absolute zero"));
          frame.dispose();
        });
  }
}
