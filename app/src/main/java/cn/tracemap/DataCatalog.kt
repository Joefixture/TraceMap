package cn.tracemap

import org.json.JSONObject
import java.security.*
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.io.File

internal data class DataFile(val url:String,val size:Long,val digest:String)
internal data class DataCatalog(val month:String,val city:DataFile,val asn:DataFile){
 companion object{
  fun verify(bytes:ByteArray,key:ByteArray):DataCatalog{
   require(bytes.size<=16384)
   val outer=JSONObject(bytes.toString(Charsets.UTF_8))
   val raw=Base64.getDecoder().decode(outer.getString("payload"))
   val verifier=Signature.getInstance("SHA256withECDSA")
   verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(key)))
   verifier.update(raw)
   require(verifier.verify(Base64.getDecoder().decode(outer.getString("signature"))))
   val json=JSONObject(raw.toString(Charsets.UTF_8))
   val month=json.getString("month")
   require(month.matches(Regex("20[0-9]{2}-(0[1-9]|1[012])")))
   fun parse(type:String,max:Long):DataFile{
    val obj=json.getJSONObject(type)
    val file=DataFile(obj.getString("url"),obj.getLong("size"),obj.getString("sha256"))
    require(file.url=="https://download.db-ip.com/free/dbip-$type-lite-$month.csv.gz")
    require(file.size in 1..max&&file.digest.matches(Regex("[a-f0-9]{64}")))
    return file
   }
   return DataCatalog(month,parse("city",180000000),parse("asn",50000000))
  }
 }
}
