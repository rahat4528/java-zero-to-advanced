package dev.javaprojects.digitalsignature;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

/** Swing application hosting both the visual signature pad and cryptographic sign/verify suite. */
public final class SignaturePadFrame extends JFrame {
  private static final long serialVersionUID = 1L;

  private final transient SignaturePadModel padModel = new SignaturePadModel();
  private final DrawingSurface canvas = new DrawingSurface(padModel);
  private final JSlider widthSlider = new JSlider(1, 10, 4);
  private final JTextField typedField = new JTextField(16);
  private final transient PemKeyStore keyStore = new PemKeyStore();
  private final transient FileSigner fileSigner = new FileSigner(keyStore, Clock.systemUTC());

  private final JComboBox<SignatureAlgorithm> algoBox =
      new JComboBox<>(SignatureAlgorithm.values());
  private final JTextField payloadField = new JTextField(28);
  private final JTextField privKeyField = new JTextField(28);
  private final JTextField pubKeyField = new JTextField(28);
  private final JTextField envelopeField = new JTextField(28);
  private final JPasswordField passphraseField = new JPasswordField(18);
  private final JTextArea cryptoLog = new JTextArea(12, 50);

  private transient BufferedImage activeRendered;

  /** Initializes tabbed signature pad and cryptographic sign/verify window. */
  public SignaturePadFrame() {
    super("08-Digital-Signature-Maker");
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setSize(960, 680);
    setLocationRelativeTo(null);

    JTabbedPane tabs = new JTabbedPane();
    tabs.addTab("Visual Signature Pad", buildPadTab());
    tabs.addTab("File Sign & Verify", buildCryptoTab());
    setLayout(new BorderLayout());
    add(tabs, BorderLayout.CENTER);
  }

  private JPanel buildPadTab() {
    JPanel root = new JPanel(new BorderLayout(8, 8));
    JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
    JButton clearBtn = new JButton("Clear");
    JButton typeBtn = new JButton("Render Typed");
    JButton pngBtn = new JButton("Export Trimmed PNG");
    JButton svgBtn = new JButton("Export SVG");
    JButton stampBtn = new JButton("Stamp Onto Image");

    clearBtn.addActionListener(e -> {
      padModel.clear();
      activeRendered = null;
      canvas.repaint();
    });
    typeBtn.addActionListener(e -> {
      String text = typedField.getText();
      if (!text.isBlank()) {
        activeRendered =
            SignaturePadModel.renderTypedSignature(
                text, canvas.getWidth(), canvas.getHeight(), canvas.inkColor(), 54f);
        canvas.setOverrideImage(activeRendered);
      }
    });
    pngBtn.addActionListener(e -> exportTrimmedPng());
    svgBtn.addActionListener(e -> exportSvg());
    stampBtn.addActionListener(e -> stampOntoTargetImage());

    widthSlider.addChangeListener(e -> canvas.setStrokeWidth(widthSlider.getValue()));
    controls.add(new JLabel("Stroke:"));
    controls.add(widthSlider);
    controls.add(new JLabel("Typed:"));
    controls.add(typedField);
    controls.add(typeBtn);
    controls.add(clearBtn);
    controls.add(pngBtn);
    controls.add(svgBtn);
    controls.add(stampBtn);

    canvas.setBorder(BorderFactory.createLineBorder(Color.GRAY));
    root.add(controls, BorderLayout.NORTH);
    root.add(canvas, BorderLayout.CENTER);
    return root;
  }

  private JPanel buildCryptoTab() {
    JPanel root = new JPanel(new BorderLayout(8, 8));
    JPanel form = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
    form.setPreferredSize(new Dimension(920, 210));

    JButton genKeysBtn = new JButton("Generate Encrypted Keypair...");
    JButton signBtn = new JButton("Sign File -> .sig.json");
    JButton verifyBtn = new JButton("Verify Signature");
    JButton pickPayloadBtn = new JButton("Payload...");
    JButton pickPrivBtn = new JButton("Priv PEM...");
    JButton pickPubBtn = new JButton("Pub PEM...");
    JButton pickEnvBtn = new JButton(".sig.json...");

    pickPayloadBtn.addActionListener(e -> chooseFile(payloadField));
    pickPrivBtn.addActionListener(e -> chooseFile(privKeyField));
    pickPubBtn.addActionListener(e -> chooseFile(pubKeyField));
    pickEnvBtn.addActionListener(e -> chooseFile(envelopeField));
    genKeysBtn.addActionListener(e -> generateKeypairDialog());
    signBtn.addActionListener(e -> runSignAsync());
    verifyBtn.addActionListener(e -> runVerifyAsync());

    form.add(new JLabel("Algorithm:"));
    form.add(algoBox);
    form.add(genKeysBtn);
    form.add(new JLabel("Passphrase:"));
    form.add(passphraseField);
    form.add(new JLabel("Payload:"));
    form.add(payloadField);
    form.add(pickPayloadBtn);
    form.add(new JLabel("Priv PEM:"));
    form.add(privKeyField);
    form.add(pickPrivBtn);
    form.add(new JLabel("Pub PEM:"));
    form.add(pubKeyField);
    form.add(pickPubBtn);
    form.add(new JLabel("Envelope:"));
    form.add(envelopeField);
    form.add(pickEnvBtn);
    form.add(signBtn);
    form.add(verifyBtn);

    cryptoLog.setEditable(false);
    root.add(form, BorderLayout.NORTH);
    root.add(new JScrollPane(cryptoLog), BorderLayout.CENTER);
    return root;
  }

  private void exportTrimmedPng() {
    try {
      BufferedImage img = captureCurrentSignatureImage();
      BufferedImage trimmed = SignaturePadModel.trimTransparent(img, 8);
      JFileChooser chooser = new JFileChooser();
      chooser.setSelectedFile(new java.io.File("signature.png"));
      if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
        SignaturePadModel.exportPng(trimmed, chooser.getSelectedFile().toPath());
      }
    } catch (RuntimeException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Export Failed", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void exportSvg() {
    JFileChooser chooser = new JFileChooser();
    chooser.setSelectedFile(new java.io.File("signature.svg"));
    if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
      padModel.exportSvg(canvas.getWidth(), canvas.getHeight(), chooser.getSelectedFile().toPath());
    }
  }

  private void stampOntoTargetImage() {
    try {
      BufferedImage trimmed = SignaturePadModel.trimTransparent(captureCurrentSignatureImage(), 4);
      JFileChooser open = new JFileChooser();
      if (open.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
        return;
      }
      BufferedImage base = ImageIO.read(open.getSelectedFile());
      if (base == null) {
        throw new SigToolException(1, "Unsupported base image file.");
      }
      BufferedImage stamped = SignaturePadModel.stampSignature(base, trimmed, 0.65, 0.72, 0.25);
      JFileChooser save = new JFileChooser();
      save.setSelectedFile(new java.io.File("stamped.png"));
      if (save.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
        SignaturePadModel.exportPng(stamped, save.getSelectedFile().toPath());
      }
    } catch (IOException | RuntimeException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Stamp Failed", JOptionPane.ERROR_MESSAGE);
    }
  }

  private BufferedImage captureCurrentSignatureImage() {
    if (activeRendered != null) {
      return activeRendered;
    }
    return padModel.renderTransparent(
        Math.max(400, canvas.getWidth()), Math.max(200, canvas.getHeight()));
  }

  private void chooseFile(JTextField field) {
    JFileChooser chooser = new JFileChooser();
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      field.setText(chooser.getSelectedFile().getAbsolutePath());
    }
  }

  private void generateKeypairDialog() {
    char[] pass = passphraseField.getPassword();
    if (pass.length == 0) {
      JOptionPane.showMessageDialog(this, "Enter a passphrase first.", "Missing Passphrase",
          JOptionPane.WARNING_MESSAGE);
      return;
    }
    JFileChooser chooser = new JFileChooser();
    chooser.setSelectedFile(new java.io.File("keypair"));
    if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
      Arrays.fill(pass, '\0');
      return;
    }
    Path prefix = chooser.getSelectedFile().toPath();
    SignatureAlgorithm algo = (SignatureAlgorithm) algoBox.getSelectedItem();
    Path priv = Path.of(prefix + ".key.pem");
    Path pub = Path.of(prefix + ".pub.pem");
    new SwingWorker<Void, Void>() {
      @Override
      protected Void doInBackground() {
        try {
          var pair = keyStore.generateKeyPair(algo);
          keyStore.saveKeyPair(pair, priv, pub, pass);
        } finally {
          PassphraseReader.zero(pass);
        }
        return null;
      }

      @Override
      protected void done() {
        try {
          get();
          privKeyField.setText(priv.toString());
          pubKeyField.setText(pub.toString());
          cryptoLog.append("Generated " + algo.id() + " encrypted PEM pair.\n");
        } catch (Exception ex) {
          cryptoLog.append("Keygen error: " + ex.getMessage() + "\n");
        }
      }
    }.execute();
  }

  private void runSignAsync() {
    char[] pass = passphraseField.getPassword();
    SignatureAlgorithm algo = (SignatureAlgorithm) algoBox.getSelectedItem();
    Path payload = Path.of(payloadField.getText().trim());
    Path priv = Path.of(privKeyField.getText().trim());
    Path pub = Path.of(pubKeyField.getText().trim());
    Path env = Path.of(payload + ".sig.json");
    new SwingWorker<SignatureEnvelope, Void>() {
      @Override
      protected SignatureEnvelope doInBackground() {
        try {
          SignatureEnvelope created = fileSigner.sign(payload, priv, pub, pass, algo);
          created.writeToFile(env);
          return created;
        } finally {
          PassphraseReader.zero(pass);
        }
      }

      @Override
      protected void done() {
        try {
          SignatureEnvelope res = get();
          envelopeField.setText(env.toString());
          cryptoLog.append("Signed -> " + env + " | digest=" + res.digest() + "\n");
        } catch (Exception ex) {
          cryptoLog.append("Sign error: " + ex.getMessage() + "\n");
        }
      }
    }.execute();
  }

  private void runVerifyAsync() {
    Path payload = Path.of(payloadField.getText().trim());
    Path pub = Path.of(pubKeyField.getText().trim());
    Path env = Path.of(envelopeField.getText().trim());
    new SwingWorker<FileSigner.VerifyResult, Void>() {
      @Override
      protected FileSigner.VerifyResult doInBackground() {
        return fileSigner.verify(payload, env, pub);
      }

      @Override
      protected void done() {
        try {
          FileSigner.VerifyResult res = get();
          cryptoLog.append("Verify [" + res.valid() + "]: " + res.message() + "\n");
        } catch (Exception ex) {
          cryptoLog.append("Verify error: " + ex.getMessage() + "\n");
        }
      }
    }.execute();
  }

  /** Interactive Swing drawing surface capturing stroke coordinates and timestamps. */
  private static final class DrawingSurface extends JPanel {
    private static final long serialVersionUID = 1L;
    private final transient SignaturePadModel model;
    private transient List<SignaturePadModel.StrokePoint> activePoints;
    private transient BufferedImage overrideImage;
    private double strokeWidth = 4.0;
    private Color ink = new Color(18, 36, 92);

    DrawingSurface(SignaturePadModel model) {
      this.model = model;
      setBackground(Color.WHITE);
      MouseAdapter adapter =
          new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
              overrideImage = null;
              activePoints = new ArrayList<>();
              activePoints.add(
                  new SignaturePadModel.StrokePoint(
                      e.getX(), e.getY(), System.currentTimeMillis()));
              repaint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
              if (activePoints != null) {
                activePoints.add(
                    new SignaturePadModel.StrokePoint(
                        e.getX(), e.getY(), System.currentTimeMillis()));
                repaint();
              }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
              if (activePoints != null) {
                activePoints.add(
                    new SignaturePadModel.StrokePoint(
                        e.getX(), e.getY(), System.currentTimeMillis()));
                model.addStroke(new SignaturePadModel.Stroke(activePoints, ink, strokeWidth));
                activePoints = null;
                repaint();
              }
            }
          };
      addMouseListener(adapter);
      addMouseMotionListener(adapter);
    }

    Color inkColor() {
      return ink;
    }

    void setStrokeWidth(double strokeWidth) {
      this.strokeWidth = strokeWidth;
    }

    void setOverrideImage(BufferedImage image) {
      this.overrideImage = image;
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      super.paintComponent(g);
      Graphics2D g2 = (Graphics2D) g;
      if (overrideImage != null) {
        g2.drawImage(overrideImage, 0, 0, null);
        return;
      }
      BufferedImage img = model.renderTransparent(Math.max(1, getWidth()), Math.max(1, getHeight()));
      g2.drawImage(img, 0, 0, null);
      if (activePoints != null && activePoints.size() > 1) {
        g2.setColor(ink);
        for (int i = 1; i < activePoints.size(); i++) {
          var a = activePoints.get(i - 1);
          var b = activePoints.get(i);
          g2.drawLine((int) a.x(), (int) a.y(), (int) b.x(), (int) b.y());
        }
      }
    }
  }
}
