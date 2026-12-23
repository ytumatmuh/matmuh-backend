package com.matmuh.matmuhsite.core.helpers;

import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.Staff;

public final class InstructorNames {

    private InstructorNames() {}

    public static String of(LectureOffering offering) {
        if (offering == null) {
            return null;
        }

        var staff = offering.getStaff();
        if (staff != null) {
            return of(staff);
        }

        return offering.getInstructorRawName();
    }

    public static String of(Staff staff) {
        return (staff.getFirstName() + " " + staff.getLastName()).trim();
    }
}
