package dev.javaprojects.crimerecord;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;

/** Swing application providing login, RBAC-gated case management, and audit verification views. */
public final class CrimeRecordFrame extends JFrame {
  private static final long serialVersionUID = 1L;

  private final transient AuthService authService;
  private final transient CrimeRecordService recordService;
  private final transient AuditLogService auditLogService;
  private transient AuthService.Session activeSession;

  private final JTextField userField = new JTextField(14);
  private final JPasswordField passField = new JPasswordField(14);
  private final JLabel sessionLabel = new JLabel("Not signed in");

  private final JComboBox<String> statusBox =
      new JComboBox<>(new String[] {"ALL", "OPEN", "UNDER_INVESTIGATION", "CLOSED"});
  private final JTextField filterField = new JTextField(16);
  private final DefaultTableModel caseModel =
      new DefaultTableModel(new Object[] {"ID", "Case #", "Title", "Severity", "Status", "Lead"}, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int col) {
          return false;
        }
      };
  private final JTable caseTable = new JTable(caseModel);
  private final JTextArea detailArea = new JTextArea(10, 50);
  private final JTextArea auditArea = new JTextArea(12, 50);

  /** Builds the Swing desktop window around existing auth, record, and audit services. */
  public CrimeRecordFrame(
      AuthService authService, CrimeRecordService recordService, AuditLogService auditLogService) {
    super("09-Crime-Record-Manager (Fictional Educational System)");
    this.authService = authService;
    this.recordService = recordService;
    this.auditLogService = auditLogService;
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setSize(980, 680);
    setLocationRelativeTo(null);

    JLabel banner =
        new JLabel(
            " FICTIONAL EDUCATIONAL SOFTWARE ONLY — NO REAL PERSONAL DATA OR OFFICIAL RECORDS ");
    banner.setOpaque(true);
    banner.setBackground(new Color(255, 240, 195));
    banner.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));

    JPanel authBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    JButton loginBtn = new JButton("Login");
    JButton logoutBtn = new JButton("Logout");
    loginBtn.addActionListener(e -> doLogin());
    logoutBtn.addActionListener(e -> doLogout());
    authBar.add(new JLabel("User:"));
    authBar.add(userField);
    authBar.add(new JLabel("Password:"));
    authBar.add(passField);
    authBar.add(loginBtn);
    authBar.add(logoutBtn);
    authBar.add(sessionLabel);

    JPanel northPanel = new JPanel(new BorderLayout());
    northPanel.add(banner, BorderLayout.NORTH);
    northPanel.add(authBar, BorderLayout.SOUTH);

    JTabbedPane tabs = new JTabbedPane();
    tabs.addTab("Cases & Persons", buildCasesTab());
    tabs.addTab("Audit Integrity", buildAuditTab());

    setLayout(new BorderLayout());
    add(northPanel, BorderLayout.NORTH);
    add(tabs, BorderLayout.CENTER);
  }

  private JPanel buildCasesTab() {
    JPanel panel = new JPanel(new BorderLayout(6, 6));
    JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
    JButton searchBtn = new JButton("Search");
    JButton timelineBtn = new JButton("Inspect Selected");
    JButton exportBtn = new JButton("Export HTML");
    searchBtn.addActionListener(e -> refreshCases());
    timelineBtn.addActionListener(e -> inspectSelectedCase());
    exportBtn.addActionListener(e -> exportSelectedHtml());
    controls.add(new JLabel("Status:"));
    controls.add(statusBox);
    controls.add(new JLabel("Filter:"));
    controls.add(filterField);
    controls.add(searchBtn);
    controls.add(timelineBtn);
    controls.add(exportBtn);

    detailArea.setEditable(false);
    panel.add(controls, BorderLayout.NORTH);
    panel.add(new JScrollPane(caseTable), BorderLayout.CENTER);
    panel.add(new JScrollPane(detailArea), BorderLayout.SOUTH);
    return panel;
  }

  private JPanel buildAuditTab() {
    JPanel panel = new JPanel(new BorderLayout(6, 6));
    JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
    JButton verifyBtn = new JButton("Verify Hash Chain");
    verifyBtn.addActionListener(e -> verifyAuditChain());
    top.add(verifyBtn);
    auditArea.setEditable(false);
    panel.add(top, BorderLayout.NORTH);
    panel.add(new JScrollPane(auditArea), BorderLayout.CENTER);
    return panel;
  }

  private void doLogin() {
    char[] pw = passField.getPassword();
    passField.setText("");
    try {
      activeSession = authService.login(userField.getText(), pw);
      sessionLabel.setText(
          "Signed in: " + activeSession.username() + " [" + activeSession.role() + "]");
      refreshCases();
    } catch (CrimeRecordException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Login Error", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void doLogout() {
    authService.logout(activeSession);
    activeSession = null;
    sessionLabel.setText("Not signed in");
    caseModel.setRowCount(0);
    detailArea.setText("");
  }

  private void refreshCases() {
    if (activeSession == null) {
      return;
    }
    try {
      String statusSel = String.valueOf(statusBox.getSelectedItem());
      CrimeRecordService.CaseStatus st =
          "ALL".equals(statusSel) ? null : CrimeRecordService.CaseStatus.valueOf(statusSel);
      List<CrimeRecordService.CaseRecord> list =
          recordService.searchCases(
              activeSession, st, null, null, null, null, filterField.getText());
      caseModel.setRowCount(0);
      for (CrimeRecordService.CaseRecord c : list) {
        caseModel.addRow(
            new Object[] {
              c.id(), c.caseNumber(), c.title(), c.severity(), c.status(), c.leadOfficer()
            });
      }
    } catch (CrimeRecordException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Query Error", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void inspectSelectedCase() {
    int row = caseTable.getSelectedRow();
    if (activeSession == null || row < 0) {
      return;
    }
    long caseId = ((Number) caseModel.getValueAt(row, 0)).longValue();
    try {
      List<CrimeRecordService.PersonRecord> persons =
          recordService.listPersonsForCase(activeSession, caseId);
      List<CrimeRecordService.TimelineEvent> timeline =
          recordService.getCaseTimeline(activeSession, caseId);
      StringBuilder sb = new StringBuilder();
      sb.append("Persons (role=").append(activeSession.role()).append("):\n");
      for (var p : persons) {
        sb.append(" - ")
            .append(p.fullName())
            .append(" [")
            .append(p.roleInCase())
            .append("] DOB=")
            .append(p.dob())
            .append(" Contact=")
            .append(p.contactInfo())
            .append('\n');
      }
      sb.append("\nTimeline:\n");
      for (var t : timeline) {
        sb.append(" - ")
            .append(t.timestampUtc())
            .append(" [")
            .append(t.category())
            .append("] ")
            .append(t.details())
            .append('\n');
      }
      detailArea.setText(sb.toString());
    } catch (CrimeRecordException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void exportSelectedHtml() {
    int row = caseTable.getSelectedRow();
    if (activeSession == null || row < 0) {
      return;
    }
    long caseId = ((Number) caseModel.getValueAt(row, 0)).longValue();
    detailArea.setText(recordService.exportCaseHtml(activeSession, caseId));
  }

  private void verifyAuditChain() {
    AuditLogService.VerificationResult res = auditLogService.verifyChain();
    auditArea.setText(res.message() + "\n");
    for (AuditLogService.AuditEntry entry : auditLogService.listEntries()) {
      auditArea.append(
          String.format(
              "#%d [%s] %s (%s) -> %s %s:%s hash=%.12s...\n",
              entry.seqId(),
              entry.timestampUtc(),
              entry.actor(),
              entry.role(),
              entry.action(),
              entry.targetType(),
              entry.targetId(),
              entry.rowHash()));
    }
  }
}
