package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.CommonBundle;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.BrowserLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.GridLayout;
import java.awt.Image;
import java.util.Objects;

public final class SupportDialog extends DialogWrapper {
    private static final String REPOSITORY = "https://github.com/AR-Kermit/Jetbrains-UEToolkit";

    public SupportDialog(@Nullable Project project) {
        super(project, false);
        setTitle(msg("action.UEBuildProgress.Support.text"));
        setOKButtonText(CommonBundle.getCloseButtonText());
        setResizable(false);
        init();
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{getOKAction()};
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        int gap = JBUI.scale(20);
        JPanel links = new JPanel(new GridLayout(0, 2, gap, JBUI.scale(8)));
        links.add(link(AllIcons.Vcs.Vendors.Github, msg("support.repository"), REPOSITORY));
        links.add(link(AllIcons.Nodes.Plugin, msg("support.marketplace"),
                "https://plugins.jetbrains.com/plugin/37376-ue-toolkit"));
        links.add(link(AllIcons.Actions.StartDebugger, msg("support.issues"), REPOSITORY + "/issues"));
        links.add(link(AllIcons.General.Balloon, msg("support.discussions"), REPOSITORY + "/discussions"));

        Icon heart = IconLoader.getIcon("/icons/support.svg", SupportDialog.class);
        JPanel sponsors = new JPanel(new GridLayout(1, 2, gap, 0));
        sponsors.add(link(heart, "Liberapay", "https://liberapay.com/AR_Kermit/donate"));
        sponsors.add(link(heart, msg("support.afdian"), "https://ifdian.net/a/ar_kermit"));

        JPanel codes = new JPanel(new GridLayout(1, 2, gap, 0));
        codes.add(paymentCode("/support/alipay.png", msg("support.alipay")));
        codes.add(paymentCode("/support/wechat.png", msg("support.wechat")));

        return FormBuilder.createFormBuilder()
                .addComponent(links)
                .addComponent(new TitledSeparator(msg("support.sponsor")), 16)
                .addComponent(sponsors)
                .addComponent(codes, 12)
                .getPanel();
    }

    private static BrowserLink link(Icon icon, String text, String url) {
        BrowserLink link = new BrowserLink(icon, text, url, url);
        link.setHorizontalAlignment(SwingConstants.LEADING);
        link.setHorizontalTextPosition(SwingConstants.TRAILING);
        link.setIconTextGap(JBUI.scale(6));
        return link;
    }

    private static JBLabel paymentCode(String resource, String name) {
        Image image = new ImageIcon(Objects.requireNonNull(SupportDialog.class.getResource(resource))).getImage();
        int size = JBUI.scale(184);
        ImageIcon code = new ImageIcon(image.getScaledInstance(size, size, Image.SCALE_AREA_AVERAGING));
        JBLabel label = new JBLabel(name, code, SwingConstants.CENTER);
        label.setHorizontalTextPosition(SwingConstants.CENTER);
        label.setVerticalTextPosition(SwingConstants.BOTTOM);
        label.setIconTextGap(JBUI.scale(6));
        return label;
    }
}
