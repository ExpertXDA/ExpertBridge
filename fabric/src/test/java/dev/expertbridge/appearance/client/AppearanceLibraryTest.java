package dev.expertbridge.appearance.client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AppearanceLibraryTest {
    private static byte[] archive(String path, byte[] data) throws IOException {
        var out=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(out)){
            zip.putNextEntry(new ZipEntry(path));
            zip.write(data);
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    @Test void pathAndInflationLimits() throws IOException {
        for (String path : new String[]{"../test", "assets/../../x", "/outside", "assets//x", "X:folder"}) {
            var bytes=archive(path,new byte[]{1});
            assertThrows(IllegalArgumentException.class,()->AppearanceLibrary.unzip(bytes));
        }
        var large=archive("catalog.json",new byte[512*1024+1]);
        assertThrows(IllegalArgumentException.class,()->AppearanceLibrary.unzip(large));
    }

    @Test void foreignNamespaceCannotReplaceLocalUi() throws IOException {
        for (var ns : new String[]{"minecraft","expertbridge","realms","bridge_appearance"}) {
            String header="{\"schema\":1,\"namespace\":\""+ns+"\"}";
            var bytes=archive("catalog.json",header.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var error=assertThrows(IllegalArgumentException.class,()->AppearanceLibrary.read(bytes));
            assertTrue(error.getMessage().contains("namespace"));
        }
    }
}
