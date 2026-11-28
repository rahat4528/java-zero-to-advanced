package dev.javaprojects.hotelbooking;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/** Swing occupancy matrix viewer and front-desk/manager reservation workbench. */
public final class HotelBookingFrame extends JFrame {
  private static final long serialVersionUID = 1L;
  private static final int GRID_DAYS = 7;

  private final transient BookingService service;
  private transient LocalDate windowStart = LocalDate.of(2026, 7, 10);

  private final JComboBox<BookingService.StaffRole> roleBox =
      new JComboBox<>(BookingService.StaffRole.values());
  private final JTextField guestField = new JTextField(12);
  private final JTextField roomIdField = new JTextField("1", 3);
  private final JTextField checkInField = new JTextField("2026-07-10", 9);
  private final JTextField checkOutField = new JTextField("2026-07-12", 9);
  private final JTextField discountField = new JTextField("0", 3);
  private final JLabel kpiLabel = new JLabel("Occupancy: -");
  private final DefaultTableModel gridModel = new DefaultTableModel() {
    private static final long serialVersionUID = 1L;

    @Override
    public boolean isCellEditable(int row, int col) {
      return false;
    }
  };
  private final JTable occupancyGrid = new JTable(gridModel);

  /** Builds Swing hotel occupancy grid and reservation controls backed by {@code service}. */
  public HotelBookingFrame(BookingService service, LocalDate initialStart) {
    super("20-Hotel-Booking-System");
    this.service = service;
    if (initialStart != null) {
      this.windowStart = initialStart;
    }
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setSize(1020, 620);
    setLocationRelativeTo(null);

    JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
    JButton bookBtn = new JButton("Reserve");
    JButton refreshBtn = new JButton("Refresh Grid");
    bookBtn.addActionListener(e -> createBookingFromUi());
    refreshBtn.addActionListener(e -> refreshGrid());

    controls.add(new JLabel("Role:"));
    controls.add(roleBox);
    controls.add(new JLabel("Guest:"));
    controls.add(guestField);
    controls.add(new JLabel("Room ID:"));
    controls.add(roomIdField);
    controls.add(new JLabel("In:"));
    controls.add(checkInField);
    controls.add(new JLabel("Out:"));
    controls.add(checkOutField);
    controls.add(new JLabel("Disc%:"));
    controls.add(discountField);
    controls.add(bookBtn);
    controls.add(refreshBtn);

    kpiLabel.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
    occupancyGrid.setDefaultRenderer(Object.class, new GridCellRenderer());

    JPanel north = new JPanel(new BorderLayout());
    north.add(controls, BorderLayout.NORTH);
    north.add(kpiLabel, BorderLayout.SOUTH);

    setLayout(new BorderLayout(6, 6));
    add(north, BorderLayout.NORTH);
    add(new JScrollPane(occupancyGrid), BorderLayout.CENTER);
    refreshGrid();
  }

  private void createBookingFromUi() {
    try {
      BookingService.StaffRole role = (BookingService.StaffRole) roleBox.getSelectedItem();
      long roomId = Long.parseLong(roomIdField.getText().trim());
      LocalDate in = LocalDate.parse(checkInField.getText().trim());
      LocalDate out = LocalDate.parse(checkOutField.getText().trim());
      int disc = Integer.parseInt(discountField.getText().trim());
      service.createReservation(role, roomId, guestField.getText(), in, out, disc, true);
      refreshGrid();
    } catch (RuntimeException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Booking Error", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void refreshGrid() {
    List<BookingService.Room> rooms = service.listRooms();
    List<BookingService.Reservation> reservations = service.listReservations();

    List<String> cols = new ArrayList<>();
    cols.add("Room");
    for (int d = 0; d < GRID_DAYS; d++) {
      cols.add(windowStart.plusDays(d).toString());
    }
    gridModel.setColumnIdentifiers(cols.toArray());
    gridModel.setRowCount(0);

    for (BookingService.Room room : rooms) {
      Object[] row = new Object[GRID_DAYS + 1];
      row[0] = room.roomNumber() + " (" + room.roomType() + ")";
      for (int d = 0; d < GRID_DAYS; d++) {
        LocalDate night = windowStart.plusDays(d);
        if (service.isUnderMaintenance(room.id(), night)) {
          row[d + 1] = "MAINT";
        } else {
          String occupant = "OPEN";
          for (BookingService.Reservation r : reservations) {
            if (r.roomId() == room.id()
                && (r.status() == BookingService.ReservationStatus.CONFIRMED
                    || r.status() == BookingService.ReservationStatus.CHECKED_IN)
                && !night.isBefore(r.checkInDate())
                && night.isBefore(r.checkOutDate())) {
              occupant = r.guestName() + " (#" + r.id() + ")";
              break;
            }
          }
          row[d + 1] = occupant;
        }
      }
      gridModel.addRow(row);
    }

    BookingService.HotelKpis kpis =
        service.computeKpis(windowStart, windowStart.plusDays(GRID_DAYS));
    kpiLabel.setText(
        String.format(
            Locale.ROOT,
            "Occupancy: %.1f%% (%d/%d nights) | ADR: $%.2f | RevPAR: $%.2f | Balanced: %s",
            kpis.occupancyPercent(),
            kpis.occupiedRoomNights(),
            kpis.availableRoomNights(),
            kpis.adrCents() / 100.0,
            kpis.revparCents() / 100.0,
            kpis.invoicesMatchPayments()));
  }

  private static final class GridCellRenderer extends DefaultTableCellRenderer {
    private static final long serialVersionUID = 1L;

    @Override
    public Component getTableCellRendererComponent(
        JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
      Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
      String txt = value == null ? "" : value.toString();
      if (column == 0) {
        c.setBackground(new Color(240, 244, 248));
      } else if ("OPEN".equals(txt)) {
        c.setBackground(new Color(220, 252, 231));
      } else if ("MAINT".equals(txt)) {
        c.setBackground(new Color(254, 226, 226));
      } else {
        c.setBackground(new Color(219, 234, 254));
      }
      return c;
    }
  }
}
