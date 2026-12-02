package dev.expertbridge.avatar.contact;
import org.joml.*;
final class ContactChecks {
 static float range(float x,float lo,float hi){if(!Float.isFinite(x)||x<lo||x>hi)throw new IllegalArgumentException("Contact value outside finite range");return x;}
 static void matrix(Matrix4fc m){if(m==null||!m.isFinite()||java.lang.Math.abs(m.determinant())<1e-12f)throw new IllegalArgumentException("Noninvertible frame matrix");}
 static Vector3f vector(Vector3fc v){if(v==null||!v.isFinite())throw new IllegalArgumentException("Nonfinite vector");return new Vector3f(v);}
}
