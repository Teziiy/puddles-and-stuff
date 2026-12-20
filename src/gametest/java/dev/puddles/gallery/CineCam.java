package dev.puddles.gallery;

/** A free camera for the gallery capture: while active, the view sits here instead of on the player. */
public final class CineCam {
	public static volatile boolean active;
	public static volatile double x, y, z;
	public static volatile float yaw, pitch;

	private CineCam() {}

	public static void set(double x, double y, double z, double tx, double ty, double tz) {
		double dx = tx - x, dy = ty - y, dz = tz - z;
		CineCam.yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		CineCam.pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
		CineCam.x = x;
		CineCam.y = y;
		CineCam.z = z;
		active = true;
	}
}
