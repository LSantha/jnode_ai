/*
 * JNode native replacement for sun.security.ec.ECKeyPairGenerator.
 */
package sun.security.ec;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import sun.security.util.ECUtil;

class NativeECKeyPairGenerator {
    private static final ConcurrentHashMap<Long, byte[]> KEYS =
            new ConcurrentHashMap<Long, byte[]>();
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    private static long[] generateECKeyPair(int keySize, byte[] encodedParams,
            byte[] seed) throws GeneralSecurityException {
        ECParameterSpec params = EcMath.getParams(encodedParams);
        BigInteger n = params.getOrder();
        BigInteger d = EcMath.randomScalar(n, seed);
        ECPoint q = EcMath.multiply(d, params.getGenerator(), params);
        if (q == null) {
            throw new GeneralSecurityException("EC public point is infinity");
        }
        byte[] pub = ECUtil.encodePoint(q, params.getCurve());
        int len = (n.bitLength() + 7) >> 3;
        byte[] priv = EcMath.toFixedUnsigned(d, len);
        long id1 = NEXT_ID.getAndIncrement();
        long id2 = NEXT_ID.getAndIncrement();
        KEYS.put(Long.valueOf(id1), priv);
        KEYS.put(Long.valueOf(id2), pub);
        return new long[] { id1, id2 };
    }

    private static byte[] getEncodedBytes(long handle) {
        byte[] result = KEYS.remove(Long.valueOf(handle));
        return result == null ? new byte[0] : result;
    }
}
