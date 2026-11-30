package net.ghostnet.core;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.ghostnet.core.MeshStore.Record;

public final class Link {
    private static final int BATCH_LIMIT = 24;
    private static final int NONCE_BYTES = 32;
    private final Router router;
    private final InputStream in;
    private final OutputStream out;
    private final boolean initiator;
    private Peer peer;

    public Link(Router router, InputStream in, OutputStream out, boolean initiator) {
        this.router = router;
        this.in = in;
        this.out = out;
        this.initiator = initiator;
    }

    public Peer handshake() throws IOException, GeneralSecurityException {
        Identity local = router.identity();
        byte[] ownNonce = Identity.random(NONCE_BYTES);
        byte[] ownCard = local.peer.encode();
        byte[] ownHello = Wire.encode(packet -> {
            Wire.bytes(packet, ownCard, Peer.CARD_LIMIT);
            packet.write(ownNonce);
        });
        Wire.writeFrame(out, Wire.HELLO, ownHello);
        byte[] remoteHello = expect(Wire.HELLO);
        DataInputStream remote = Wire.decode(remoteHello);
        Peer candidate = Peer.decode(Wire.bytes(remote, Peer.CARD_LIMIT));
        byte[] remoteNonce = new byte[NONCE_BYTES];
        remote.readFully(remoteNonce);
        Wire.end(remote);
        if (local.peer.id.equals(candidate.id)) throw new IOException("Self connection");

        Wire.writeFrame(out, Wire.PROOF, local.sign(transcript(ownHello, remoteHello)));
        byte[] signature = expect(Wire.PROOF);
        if (signature.length > 96 || !Identity.verifies(candidate, transcript(remoteHello, ownHello), signature)) {
            throw new GeneralSecurityException("Peer could not prove its identity");
        }
        peer = candidate;
        return candidate;
    }

    private static byte[] transcript(byte[] signer, byte[] other) throws IOException {
        return Wire.encode(packet -> {
            Wire.text(packet, "GhostNet link proof v1", 40);
            Wire.bytes(packet, signer, 1200);
            Wire.bytes(packet, other, 1200);
        });
    }

    public void sync() throws IOException, GeneralSecurityException {
        if (peer == null) throw new IOException("Handshake required");
        if (initiator) {
            request();
            respond();
        } else {
            respond();
            request();
        }
    }

    private void request() throws IOException, GeneralSecurityException {
        Set<UUID> known = router.inventory();
        byte[] request = Wire.encode(packet -> {
            packet.writeShort(known.size());
            for (UUID id : known) Wire.uuid(packet, id);
        });
        Wire.writeFrame(out, Wire.INVENTORY, request);

        for (int count = 0; count <= BATCH_LIMIT; count++) {
            Wire.Frame frame = Wire.readFrame(in);
            if (frame.type == Wire.BATCH_END && frame.body.length == 0) return;
            if (frame.type != Wire.RECORD || count == BATCH_LIMIT) throw new IOException("Invalid batch");
            DataInputStream packet = Wire.decode(frame.body);
            int remaining = packet.readUnsignedByte();
            if (remaining >= Envelope.MAX_HOPS) throw new IOException("Invalid hop count");
            Envelope envelope = Envelope.decode(Wire.bytes(packet, Wire.FRAME_LIMIT - 3));
            Wire.end(packet);
            router.receive(peer.id, new Record(envelope, remaining));
        }
    }

    private void respond() throws IOException {
        DataInputStream request = Wire.decode(expect(Wire.INVENTORY));
        int count = request.readUnsignedShort();
        if (count > Wire.INVENTORY_LIMIT) throw new IOException("Oversized inventory");
        Set<UUID> known = new HashSet<>();
        for (int i = 0; i < count; i++) known.add(Wire.uuid(request));
        Wire.end(request);
        router.confirmInventory(peer.id, known);
        for (Record record : router.offers(peer.id, known)) {
            byte[] body = Wire.encode(packet -> {
                packet.writeByte(record.hopsLeft - 1);
                Wire.bytes(packet, record.envelope.encode(), Wire.FRAME_LIMIT - 3);
            });
            Wire.writeFrame(out, Wire.RECORD, body);
            router.recordForward(record);
        }
        Wire.writeFrame(out, Wire.BATCH_END, new byte[0]);
    }

    private byte[] expect(int type) throws IOException {
        Wire.Frame frame = Wire.readFrame(in);
        if (frame.type != type) throw new IOException("Unexpected frame type");
        return frame.body;
    }
}
