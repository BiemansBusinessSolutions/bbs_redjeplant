package nl.redjeplant.core.plantdb

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters
import org.bouncycastle.crypto.signers.MLDSASigner
import org.bouncycastle.crypto.util.PublicKeyFactory
import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64

/** The fields of a signed plant-DB manifest.json that the app relies on. */
data class PlantDbManifest(
    val schemaVersion: String,
    val dataVersion: String,
    val speciesCount: Int,
    val file: String,
    val size: Long,
    val sha384: String,
)

class PlantDbVerificationException(message: String) : SecurityException(message)

/**
 * Verifies a plant-DB release the same way data/pipeline/verify.sh does: first the ML-DSA-65 signature over
 * the exact bytes of manifest.json (FIPS 204, pure mode, empty context, as OpenSSL `pkeyutl -rawin` makes it),
 * then the database's size and SHA-384 against the manifest. Fails closed.
 */
class PlantDbVerifier(publicKeyPem: String) {
    private val publicKey: MLDSAPublicKeyParameters = run {
        val der = Base64.getMimeDecoder().decode(
            publicKeyPem.lineSequence().filterNot { it.startsWith("-----") }.joinToString(""),
        )
        PublicKeyFactory.createKey(SubjectPublicKeyInfo.getInstance(der)) as? MLDSAPublicKeyParameters
            ?: throw IllegalArgumentException("not an ML-DSA public key")
    }

    init {
        require(publicKey.parameters == org.bouncycastle.crypto.params.MLDSAParameters.ml_dsa_65) { "expected an ML-DSA-65 key, got ${publicKey.parameters.name}" }
    }

    /** Checks the signature and returns the parsed manifest. */
    fun verifyManifest(manifestJson: ByteArray, signature: ByteArray): PlantDbManifest {
        val signer = MLDSASigner()
        signer.init(false, publicKey)
        signer.update(manifestJson, 0, manifestJson.size)
        if (!signer.verifySignature(signature)) throw PlantDbVerificationException("plant DB manifest signature is invalid")
        return parse(manifestJson)
    }

    /** Checks the database bytes against a verified manifest. */
    fun verifyDatabase(manifest: PlantDbManifest, db: InputStream) {
        val sha = MessageDigest.getInstance("SHA-384")
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            val n = db.read(buffer)
            if (n < 0) break
            sha.update(buffer, 0, n)
            size += n
        }
        if (size != manifest.size) throw PlantDbVerificationException("plant DB size $size does not match the manifest (${manifest.size})")
        val hex = sha.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (hex != manifest.sha384) throw PlantDbVerificationException("plant DB SHA-384 does not match the manifest")
    }

    private fun parse(bytes: ByteArray): PlantDbManifest {
        val m = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        val manifest = PlantDbManifest(
            schemaVersion = m.getValue("schema_version").jsonPrimitive.content,
            dataVersion = m.getValue("data_version").jsonPrimitive.content,
            speciesCount = m.getValue("species_count").jsonPrimitive.int,
            file = m.getValue("file").jsonPrimitive.content,
            size = m.getValue("size").jsonPrimitive.long,
            sha384 = m.getValue("sha384").jsonPrimitive.content,
        )
        if (manifest.file != "plant.db") throw PlantDbVerificationException("manifest names ${manifest.file}, not plant.db")
        return manifest
    }
}
