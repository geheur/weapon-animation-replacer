package com.weaponanimationreplacer;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import lombok.Getter;
import net.runelite.client.plugins.screenmarkers.ScreenMarkerPlugin;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.ui.components.PluginErrorPanel;
import net.runelite.client.util.ImageUtil;

public class WeaponAnimationReplacerPluginPanel extends PluginPanel {
    private static final ImageIcon ADD_ICON;
    private static final ImageIcon ADD_HOVER_ICON;

    private static final Color DEFAULT_BORDER_COLOR = Color.GREEN;
    private static final Color DEFAULT_FILL_COLOR = new Color(0, 255, 0, 0);

    private static final int DEFAULT_BORDER_THICKNESS = 3;

    private final JLabel addMarker = new JLabel(ADD_ICON);
    private final JLabel title = new JLabel();
    private final PluginErrorPanel noMarkersPanel = new PluginErrorPanel();
    private final JPanel markerView = new JPanel(new GridBagLayout());

    private final WeaponAnimationReplacerPlugin plugin;

    @Getter
    private Color selectedColor = DEFAULT_BORDER_COLOR;

    @Getter
    private Color selectedFillColor = DEFAULT_FILL_COLOR;

    @Getter
    private int selectedBorderThickness = DEFAULT_BORDER_THICKNESS;

	Swap currentPsSwap = null;
	int currentPsIndex = -1;
	boolean currentPsRhs;
	Swap currentAsSwap = null;
	int currentAsIndex = -1;

	static
    {
        final BufferedImage addIcon = ImageUtil.loadImageResource(ScreenMarkerPlugin.class, "add_icon.png");
        ADD_ICON = new ImageIcon(addIcon);
        ADD_HOVER_ICON = new ImageIcon(ImageUtil.alphaOffset(addIcon, 0.53f));
    }

    public WeaponAnimationReplacerPluginPanel(WeaponAnimationReplacerPlugin weaponAnimationReplacerPlugin)
    {
        this.plugin = weaponAnimationReplacerPlugin;

        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(10, 10, 10, 10));

        JPanel northPanel = new JPanel(new BorderLayout());
        northPanel.setBorder(new EmptyBorder(1, 0, 10, 0));

        title.setText("Transmog sets");
        title.setBackground(ColorScheme.DARK_GRAY_COLOR);
        title.setForeground(Color.WHITE);

        northPanel.add(title, BorderLayout.WEST);
        northPanel.add(addMarker, BorderLayout.EAST);
        partyUpdatePanel = new JPanel();
        partyUpdatePanel.setLayout(new BoxLayout(partyUpdatePanel, BoxLayout.Y_AXIS));
		northPanel.add(partyUpdatePanel, BorderLayout.NORTH);

		searchPanel = new JPanel();
		searchPanel.setLayout(new BoxLayout(searchPanel, BoxLayout.X_AXIS));
		northPanel.add(searchPanel, BorderLayout.SOUTH);

		JPanel centerPanel = new JPanel(new BorderLayout());
        centerPanel.setBackground(ColorScheme.DARK_GRAY_COLOR);

        markerView.setBackground(ColorScheme.DARK_GRAY_COLOR);

        GridBagConstraints constraints = new GridBagConstraints();
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.weightx = 1;
        constraints.gridx = 0;
        constraints.gridy = 0;

        noMarkersPanel.setContent("There's nothing interesting here.", "Click the green \"+\" button.");
        noMarkersPanel.setVisible(false);

        markerView.add(noMarkersPanel, constraints);
        constraints.gridy++;

        addMarker.setToolTipText("Add a new transmog set.");
        addMarker.addMouseListener(new MouseAdapter()
        {
            @Override
            public void mousePressed(MouseEvent mouseEvent)
            {
                addNewTransmogSet();
            }

            @Override
            public void mouseEntered(MouseEvent mouseEvent)
            {
                addMarker.setIcon(ADD_HOVER_ICON);
            }

            @Override
            public void mouseExited(MouseEvent mouseEvent)
            {
                addMarker.setIcon(ADD_ICON);
            }
        });

        centerPanel.add(markerView, BorderLayout.CENTER);

        add(northPanel, BorderLayout.NORTH);
        add(centerPanel, BorderLayout.CENTER);
    }

    public void updatePartyButton() {
		if (partyUpdateButton != null) {
			if (plugin.partyInterface.canUpdate() && plugin.partyInterface.partyData.size() > 0) {
				partyUpdateButton.setEnabled(true);
			} else {
				partyUpdateButton.setEnabled(false);
			}
		}
	}

	String search = "";
	JPanel partyUpdatePanel;
	JButton partyUpdateButton;
	JPanel searchPanel;
	volatile List<TransmogSet> searchFilteredSets = new ArrayList<>();
	volatile String searchFilteredSetsSearchString = null; // the string which `searchFilteredSets` corresponds to.
	public void rebuild()
	{
		rebuild(false);
	}
	public void rebuild(boolean onlyTransmogSets)
    {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.weightx = 1;
		constraints.weighty = 1;
		constraints.gridx = 0;
        constraints.gridy = 0;

        markerView.removeAll();

        if (!onlyTransmogSets) {
			partyUpdateButton = null;
			partyUpdatePanel.removeAll();
			if (plugin.partyInterface.partyService.isInParty())
			{
				partyUpdatePanel.add(new JLabel("In party"));
				partyUpdateButton = new JButton("Update transmog");
				updatePartyButton();
				partyUpdateButton.addActionListener(e -> {
					plugin.partyInterface.sendTransmog();
				});
				partyUpdatePanel.add(partyUpdateButton);
				constraints.gridy++;
			}

			searchPanel.removeAll();
			JTextField searchField = new JTextField(search);
			JButton searchButton = new JButton("Search");
			searchField.getDocument().addDocumentListener(new DocumentListener()
			{
				@Override public void insertUpdate(DocumentEvent e) {
					searchButton.setEnabled(!searchField.getText().equals(searchFilteredSetsSearchString));
				}
				@Override public void removeUpdate(DocumentEvent e) {
					searchButton.setEnabled(!searchField.getText().equals(searchFilteredSetsSearchString));
				}
				@Override public void changedUpdate(DocumentEvent e) { }
			});
			ActionListener searchActionListener = e -> {
				search = searchField.getText();
				if ("".equals(search))
				{
					searchFilteredSetsSearchString = search;
					searchFilteredSets = new ArrayList<>();
					rebuild(true);
				}
				else
				{
					plugin.clientThread.invoke(() -> {
						searchFilteredSets = plugin.getTransmogSets().stream().filter(ts -> ts.stringSearch(search, plugin.itemManager)).collect(Collectors.toList());
						searchFilteredSetsSearchString = search;
						SwingUtilities.invokeLater(() -> rebuild(true));
					});
				}
			};
			searchButton.addActionListener(searchActionListener);
			searchField.addActionListener(searchActionListener);
			searchPanel.add(searchField);
			searchPanel.add(searchButton);
		}

		List<TransmogSet> transmogSets = plugin.getTransmogSets();
		boolean inSearchMode = isInSearchMode();
		if (inSearchMode) {
			transmogSets = searchFilteredSets;
		}
		for (TransmogSet transmogSet : transmogSets)
		{
			markerView.add(new TransmogSetPanel(plugin, transmogSet, this, -1), constraints);
			constraints.gridy++;

			markerView.add(Box.createRigidArea(new Dimension(0, 10)), constraints);
			constraints.gridy++;
		}

		if (inSearchMode) {
			markerView.add(new JLabel((plugin.getTransmogSets().size() - transmogSets.size()) + " transmog sets omitted from search"), constraints);
			constraints.gridy++;
		} else {
			boolean empty = constraints.gridy == 0;
			noMarkersPanel.setVisible(empty);
			title.setVisible(!empty);

			markerView.add(noMarkersPanel, constraints);
			constraints.gridy++;
		}

//        markerView.add(creationPanel, constraints);
//        constraints.gridy++;
//
        repaint();
        revalidate();
    }

	private boolean isInSearchMode()
	{
		return searchFilteredSetsSearchString != null && !"".equals(searchFilteredSetsSearchString) && Objects.equals(searchFilteredSetsSearchString, search);
	}

	public void moveTransmogSetUp(TransmogSet transmogSet) {
		moveTransmogSet(transmogSet, true);
	}

	public void moveTransmogSetDown(TransmogSet transmogSet) {
		moveTransmogSet(transmogSet, false);
	}

	private void moveTransmogSet(TransmogSet transmogSet, boolean up) {
		List<TransmogSet> sets = !searchFilteredSets.isEmpty() ? searchFilteredSets : new ArrayList<>(plugin.getTransmogSets());
		int index = sets.indexOf(transmogSet);
		int destinationIndex;
		if (up) {
			if (index == 0) return;
			destinationIndex = index - 1;
		} else { // down
			if (index == sets.size() - 1) return;
			destinationIndex = index + 1;
		}
		TransmogSet ts = sets.get(destinationIndex);
		TransmogSet toMove = sets.remove(index);
		sets.add(destinationIndex, toMove);
		plugin.moveTransmogSet(transmogSet, ts);
		SwingUtilities.invokeLater(this::rebuild);
	}

	public void deleteTransmogSet(TransmogSet transmogSet)
	{
		plugin.deleteTransmogSet(transmogSet);
		searchFilteredSets.remove(transmogSet);
		SwingUtilities.invokeLater(this::rebuild);
	}

	public void addNewTransmogSet()
	{
		TransmogSet set = plugin.addNewTransmogSet();
		if (isInSearchMode()) {
			searchFilteredSets.add(0, set);
		}
		SwingUtilities.invokeLater(this::rebuild);
	}
}
