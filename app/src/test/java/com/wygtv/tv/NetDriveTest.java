package com.wygtv.tv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.util.Arrays;

import org.junit.Test;

public class NetDriveTest {
    @Test public void parsesEveryWayOfTypingTheComputer() {
        assertArrayEquals(new String[]{"192.168.1.20", "", ""}, NetDrive.parse(" 192.168.1.20 "));
        assertArrayEquals(new String[]{"NAS", "Backups", "WygTV"}, NetDrive.parse("\\\\NAS\\Backups\\WygTV"));
        assertArrayEquals(new String[]{"nas", "Backups", "TV/WygTV"}, NetDrive.parse("smb://nas/Backups/TV/WygTV/"));
        assertArrayEquals(new String[]{"pc", "Share", ""}, NetDrive.parse("//pc/Share"));
    }

    @Test public void placeFillsShareAndFolderFromAPastedPath() {
        NetDrive.Place p = new NetDrive.Place("\\\\NAS\\Backups\\TV", "", "", " eddie ", "pw");
        assertEquals("smb://NAS/Backups/TV/", p.url());
        assertEquals("\\\\NAS\\Backups\\TV", p.label());
        assertEquals("eddie", p.user);
        NetDrive.Place q = new NetDrive.Place("192.168.1.20", "/Media/", "WygTV", "", "");
        assertEquals("smb://192.168.1.20/Media/WygTV/", q.url());
    }

    @Test public void hidesAdminShares() {
        assertEquals(Arrays.asList("Backups", "media"), NetDrive.visibleShares(new String[]{"IPC$/", "media/", "C$/", "Backups/", "ADMIN$/"}));
    }
}
