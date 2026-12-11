package it.embedding.common;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;

/** Conteggio token con la codifica cl100k_base, usata da text-embedding-3-small. */
public final class Tokens {

    private static final Encoding ENC = Encodings.newLazyEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);

    private Tokens() {
    }

    public static int count(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return ENC.countTokensOrdinary(text);
    }
}
